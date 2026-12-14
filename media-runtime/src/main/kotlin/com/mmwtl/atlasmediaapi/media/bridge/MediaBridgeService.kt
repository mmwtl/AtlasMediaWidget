package com.mmwtl.atlasmediaapi.media.bridge

import android.annotation.SuppressLint
import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import androidx.core.net.toUri
import com.mmwtl.atlasmediaapi.MediaRuntime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import timber.log.Timber

class MediaBridgeService : Service() {
    companion object {
        private const val MAX_GRANTED_URIS_PER_CLIENT = 512
    }

    private data class Client(
        val packageNames: MutableSet<String>,
        val messenger: Messenger,
        val deathRecipient: IBinder.DeathRecipient,
        val grantedArtworkUris: LinkedHashSet<String> = LinkedHashSet(),
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val clients = mutableMapOf<IBinder, Client>()
    private lateinit var incomingMessenger: Messenger
    private var snapshotJob: Job? = null

    private val coordinator: MediaBackendCoordinator
        get() = MediaRuntime.coordinator(this)

    override fun onCreate() {
        super.onCreate()
        incomingMessenger = Messenger(IncomingHandler())
        snapshotJob = scope.launch {
            coordinator.stateRepository.snapshots.collectLatest { snapshot ->
                clients.values.toList().forEach { client -> sendSnapshot(client, snapshot) }
            }
        }
        scope.launch {
            var previous = coordinator.radioCatalogRepository.getCatalogInfo().favoritesScope()
            coordinator.radioCatalogRepository.catalogInfoFlow.collect { catalog ->
                val current = catalog.favoritesScope()
                if (current != previous) {
                    previous = current
                    clients.values.toList().forEach { client ->
                        send(client.messenger, MediaBridgeContract.ServerMessage.RADIO_FAVORITES_SCOPE_CHANGED,
                            Bundle().apply {
                                putInt(MediaBridgeContract.Key.PROTOCOL_VERSION,
                                    MediaBridgeContract.PROTOCOL_VERSION)
                            })
                    }
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder = incomingMessenger.binder

    override fun onDestroy() {
        snapshotJob?.cancel()
        clients.keys.toList().forEach(::removeClient)
        scope.cancel()
        super.onDestroy()
    }

    @SuppressLint("HandlerLeak")
    private inner class IncomingHandler : Handler(Looper.getMainLooper()) {
        override fun handleMessage(message: Message) {
            val version = message.data?.getInt(MediaBridgeContract.Key.PROTOCOL_VERSION, -1) ?: -1
            if (MediaBridgeContract.negotiate(version) != MediaBridgeContract.Status.OK) {
                sendProtocolError(message.replyTo, message.data, version)
                return
            }

            when (message.what) {
                MediaBridgeContract.ClientMessage.REGISTER ->
                    registerClient(message)

                MediaBridgeContract.ClientMessage.UNREGISTER ->
                    unregisterClient(message)

                MediaBridgeContract.ClientMessage.GET_SNAPSHOT ->
                    handleGetSnapshot(message)

                MediaBridgeContract.ClientMessage.COMMAND ->
                    handleCommand(message)

                MediaBridgeContract.ClientMessage.GET_RADIO_STATIONS,
                MediaBridgeContract.ClientMessage.SET_RADIO_FAVORITE ->
                    handleRadioStations(message)

                in MediaBridgeContract.ClientMessage.GET_SETTINGS..MediaBridgeContract.ClientMessage.GET_RADIO_PACK_CITIES -> {
                    // Handler recycles the incoming Message after returning; retain a copy for IO work.
                    val request = Message.obtain(message)
                    scope.launch(Dispatchers.IO) {
                        try {
                            handleSettingsRequest(request)
                        } catch (error: Exception) {
                            Timber.e(error, "Settings IPC failed")
                            sendError(request.replyTo,
                                request.data.getString(MediaBridgeContract.Key.REQUEST_ID).orEmpty(),
                                MediaBridgeContract.Status.IO_ERROR,
                                error.message ?: "Settings operation failed")
                        } finally {
                            request.recycle()
                        }
                    }
                }

                else -> sendError(
                    message.replyTo,
                    message.data?.getString(MediaBridgeContract.Key.REQUEST_ID).orEmpty(),
                    MediaBridgeContract.Status.INVALID_REQUEST,
                    "unknown message type",
                )
            }
        }
    }

    private fun handleSettingsRequest(message: Message) {
        when (message.what) {
            MediaBridgeContract.ClientMessage.GET_SETTINGS ->
                handleGetSettings(message)

            MediaBridgeContract.ClientMessage.UPDATE_SETTINGS ->
                handleUpdateSettings(message)

            MediaBridgeContract.ClientMessage.EXPORT_MEDIA_BACKUP ->
                handleExportMediaBackup(message)

            MediaBridgeContract.ClientMessage.PREPARE_MEDIA_IMPORT ->
                handlePrepareMediaImport(message)

            MediaBridgeContract.ClientMessage.COMMIT_MEDIA_IMPORT ->
                handleCommitMediaImport(message)

            MediaBridgeContract.ClientMessage.GET_IMPORT_STATUS ->
                handleGetImportStatus(message)

            MediaBridgeContract.ClientMessage.ABORT_MEDIA_IMPORT ->
                handleAbortMediaImport(message)

            MediaBridgeContract.ClientMessage.RESTORE_DEFAULT_CATALOG ->
                handleRestoreDefaultCatalog(message)

            MediaBridgeContract.ClientMessage.EXPORT_RADIO_CATALOG ->
                handleExportRadioCatalog(message)

            MediaBridgeContract.ClientMessage.IMPORT_RADIO_CATALOG ->
                handleImportRadioCatalog(message)

            MediaBridgeContract.ClientMessage.MANAGE_RADIO_CATALOG ->
                handleManageRadioCatalog(message)

            MediaBridgeContract.ClientMessage.GET_RADIO_PACK_CITIES ->
                handleGetRadioPackCities(message)
        }
    }

    private fun registerClient(message: Message) {
        val replyTo = message.replyTo ?: return
        val binder = replyTo.binder
        val packageNames = packageManager.getPackagesForUid(message.sendingUid)
            .orEmpty()
            .toSet()

        if (!coordinator.callerAccessPolicy.isAllowed(message.sendingUid, packageNames)) {
            sendError(
                replyTo,
                message.data?.getString(MediaBridgeContract.Key.REQUEST_ID).orEmpty(),
                MediaBridgeContract.Status.UNAUTHORIZED,
                "caller not authorized",
            )
            return
        }

        val existing = clients[binder]
        if (existing == null) {
            val deathRecipient = IBinder.DeathRecipient {
                scope.launch { removeClient(binder) }
            }
            try {
                binder.linkToDeath(deathRecipient, 0)
            } catch (_: RemoteException) {
                return
            }
            clients[binder] = Client(packageNames.toMutableSet(), replyTo, deathRecipient)
            coordinator.clientRegistered()
        } else {
            existing.packageNames += packageNames
        }

        val clientScale = message.data?.getInt(MediaBridgeContract.Key.UI_SCALE_TENTHS, -1) ?: -1
        if (clientScale in com.mmwtl.atlasmediaapi.settings.AtlasPreferences.MIN_UI_SCALE_TENTHS..com.mmwtl.atlasmediaapi.settings.AtlasPreferences.MAX_UI_SCALE_TENTHS) {
            coordinator.preferences.uiScaleTenths = clientScale
        }

        val isInternal = (message.sendingUid == android.os.Process.myUid()) ||
                packageNames.contains(packageName)

        send(
            replyTo,
            MediaBridgeContract.ServerMessage.REGISTERED,
            Bundle().apply {
                putInt(MediaBridgeContract.Key.PROTOCOL_VERSION, MediaBridgeContract.PROTOCOL_VERSION)
                putInt(
                    MediaBridgeContract.Key.MIN_PROTOCOL_VERSION,
                    MediaBridgeContract.MIN_PROTOCOL_VERSION,
                )
                putInt(
                    MediaBridgeContract.Key.MAX_PROTOCOL_VERSION,
                    MediaBridgeContract.MAX_PROTOCOL_VERSION,
                )
                putString(
                    MediaBridgeContract.Key.REQUEST_ID,
                    message.data?.getString(MediaBridgeContract.Key.REQUEST_ID).orEmpty(),
                )
                putInt(MediaBridgeContract.Key.STATUS, MediaBridgeContract.Status.OK)
                if (isInternal) {
                    putInt(MediaBridgeContract.Key.SETTINGS_PROTOCOL_VERSION, 1)
                }
            },
        )

        val snapshot = coordinator.stateRepository.snapshot()
        clients[binder]?.let { sendSnapshot(it, snapshot) }
    }

    private fun unregisterClient(message: Message) {
        val binder = message.replyTo?.binder ?: return
        if (clients[binder] == null) return
        removeClient(binder)
    }

    private fun handleGetSnapshot(message: Message) {
        val client = registeredClient(message) ?: return
        coordinator.requestReconcile()
        sendSnapshot(
            client,
            coordinator.stateRepository.snapshot(),
            message.data?.getString(MediaBridgeContract.Key.REQUEST_ID).orEmpty(),
        )
    }

    private fun handleCommand(message: Message) {
        val client = registeredClient(message) ?: return
        val request = message.data?.toMediaCommandRequest()
        if (request == null) {
            val rawCommand = message.data?.getString(MediaBridgeContract.Key.COMMAND).orEmpty()
            val knownCommand = runCatching { MediaCommand.valueOf(rawCommand) }.isSuccess
            sendError(
                client.messenger,
                message.data?.getString(MediaBridgeContract.Key.REQUEST_ID).orEmpty(),
                if (rawCommand.isBlank() || knownCommand) {
                    MediaBridgeContract.Status.INVALID_REQUEST
                } else {
                    MediaBridgeContract.Status.UNKNOWN_COMMAND
                },
                if (rawCommand.isBlank() || knownCommand) {
                    "invalid command payload"
                } else {
                    "unknown command: $rawCommand"
                },
            )
            return
        }

        // A newer user command replaces a source switch that is still waiting for its player or
        // for its turn; admit before launching so the order of arrival decides.
        val admitted = coordinator.commandGate.admit()
        coordinator.onUserCommandReceived()
        scope.launch(Dispatchers.IO) {
            val executed = try {
                coordinator.commandGate.run(
                    interruptible = request.command == MediaCommand.SET_SOURCE ||
                        request.command == MediaCommand.TUNE_RADIO,
                    admittedGeneration = admitted,
                ) {
                    runCatching {
                        if (coordinator.isDemoMode()) coordinator.demoBackend.execute(request)
                        else coordinator.commandRouter.execute(request)
                    }
                        .onFailure(Timber::e)
                        .getOrElse {
                            MediaCommandResult(MediaBridgeContract.Status.FAILED, it.message.orEmpty())
                        }
                }
            } catch (_: CancellationException) {
                null
            }
            val result = if (executed != null && currentCoroutineContext().isActive) executed else {
                Timber.i("Superseded %s by a newer command", request.command)
                MediaCommandResult(MediaBridgeContract.Status.FAILED, "superseded by a newer command")
            }
            scope.launch {
                clients[client.messenger.binder]?.let {
                    sendCommandResult(it, request.requestId, result)
                }
            }
        }
    }

    private fun handleRadioStations(message: Message) {
        val client = registeredClient(message) ?: return
        val data = message.data
        val requestId = data.getString(MediaBridgeContract.Key.REQUEST_ID).orEmpty()
        val editFavorite = message.what == MediaBridgeContract.ClientMessage.SET_RADIO_FAVORITE
        val useCityFavorites = editFavorite || data.getBoolean(MediaBridgeContract.Key.RADIO_CITY_FAVORITES)
        if (useCityFavorites && !isSettingsAllowed(message)) {
            sendError(client.messenger, requestId, MediaBridgeContract.Status.UNAUTHORIZED,
                "Radio favorites IPC restricted")
            return
        }
        val expectedScope = if (editFavorite) data.getString(MediaBridgeContract.Key.RADIO_FAVORITES_SCOPE) else null
        val target = if (editFavorite) RadioStationTarget(
            data.getInt(MediaBridgeContract.Key.RADIO_FREQUENCY_KHZ),
            data.getInt(MediaBridgeContract.Key.RADIO_BAND),
        ) else null
        val favorite = data.getBoolean(MediaBridgeContract.Key.RADIO_FAVORITE)
        scope.launch(Dispatchers.IO) {
            var favoritesScope = ""
            val lists = runCatching {
                val demo = coordinator.isDemoMode()
                val native = if (demo) coordinator.demoBackend.radioStationLists()
                    else coordinator.commandHost.radioStationLists(includeFavorites = !useCityFavorites)
                if (useCityFavorites) {
                    val (scopeKey, favorites) = coordinator.radioCatalogRepository.cityFavorites(
                        native?.saved?.takeIf { demo }, expectedScope, target, favorite,
                    )
                    favoritesScope = scopeKey
                    RadioStationLists(native?.saved.orEmpty(), favorites)
                } else native
            }.onFailure(Timber::e).getOrNull()
            scope.launch {
                val currentClient = clients[client.messenger.binder] ?: return@launch
                if (lists == null) {
                    sendError(
                        currentClient.messenger,
                        requestId,
                        MediaBridgeContract.Status.BACKEND_UNAVAILABLE,
                        "OneOS radio backend unavailable",
                    )
                } else {
                    sendRadioStations(currentClient, requestId, lists, favoritesScope)
                }
            }
        }
    }

    private fun registeredClient(message: Message): Client? {
        val replyTo = message.replyTo
        val client = replyTo?.binder?.let(clients::get)
        if (client == null) {
            sendError(
                replyTo,
                message.data?.getString(MediaBridgeContract.Key.REQUEST_ID).orEmpty(),
                MediaBridgeContract.Status.NOT_REGISTERED,
                "register this Messenger before requesting state or commands",
            )
            return null
        }
        return client
    }

    private fun removeClient(binder: IBinder) {
        val removed = clients.remove(binder) ?: return
        runCatching { binder.unlinkToDeath(removed.deathRecipient, 0) }
        removed.grantedArtworkUris.forEach { artworkUri ->
            removed.packageNames.forEach { packageName ->
                runCatching {
                    revokeUriPermission(
                        packageName,
                        artworkUri.toUri(),
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                }.onFailure(Timber::e)
            }
        }
        coordinator.clientUnregistered()
    }

    private fun sendSnapshot(client: Client, snapshot: MediaSnapshot, requestId: String = "") {
        grantArtworkUri(client, snapshot.artworkUri)
        val data = snapshot.toBundle().apply {
            if (requestId.isNotBlank()) putString(MediaBridgeContract.Key.REQUEST_ID, requestId)
        }
        if (!send(client.messenger, MediaBridgeContract.ServerMessage.SNAPSHOT, data)) {
            removeClient(client.messenger.binder)
        }
    }

    private fun sendRadioStations(
        client: Client,
        requestId: String,
        lists: RadioStationLists,
        favoritesScope: String,
    ) {
        (lists.saved + lists.favorites).forEach { station ->
            grantArtworkUri(client, station.artworkUri)
        }
        val data = lists.toBundle().apply {
            putString(MediaBridgeContract.Key.RADIO_FAVORITES_SCOPE, favoritesScope)
            putString(MediaBridgeContract.Key.REQUEST_ID, requestId)
            putInt(MediaBridgeContract.Key.STATUS, MediaBridgeContract.Status.OK)
            putLong(
                MediaBridgeContract.Key.GENERATION,
                coordinator.stateRepository.snapshot().generation,
            )
        }
        if (!send(client.messenger, MediaBridgeContract.ServerMessage.RADIO_STATIONS, data)) {
            removeClient(client.messenger.binder)
        }
    }

    private fun grantArtworkUri(client: Client, artworkUri: String) {
        if (artworkUri.isBlank() || !client.grantedArtworkUris.add(artworkUri)) return
        val uri = artworkUri.toUri()
        client.packageNames.forEach { packageName ->
            runCatching {
                grantUriPermission(
                    packageName,
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }.onFailure(Timber::e)
        }
        while (client.grantedArtworkUris.size > MAX_GRANTED_URIS_PER_CLIENT) {
            val oldestUri = client.grantedArtworkUris.first()
            client.grantedArtworkUris.remove(oldestUri)
            val oldestUriObj = oldestUri.toUri()
            client.packageNames.forEach { packageName ->
                runCatching {
                    revokeUriPermission(
                        packageName,
                        oldestUriObj,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                }.onFailure(Timber::e)
            }
        }
    }

    private fun sendCommandResult(
        client: Client,
        requestId: String,
        result: MediaCommandResult,
    ) {
        send(
            client.messenger,
            MediaBridgeContract.ServerMessage.COMMAND_RESULT,
            Bundle().apply {
                putInt(MediaBridgeContract.Key.PROTOCOL_VERSION, MediaBridgeContract.PROTOCOL_VERSION)
                putString(MediaBridgeContract.Key.REQUEST_ID, requestId)
                putInt(MediaBridgeContract.Key.STATUS, result.status)
                putString(MediaBridgeContract.Key.MESSAGE, result.message)
                putLong(
                    MediaBridgeContract.Key.GENERATION,
                    coordinator.stateRepository.snapshot().generation,
                )
            },
        )
    }

    private fun isSettingsAllowed(message: Message): Boolean {
        val sendingUid = message.sendingUid
        if (sendingUid == android.os.Process.myUid()) return true
        val packages = packageManager.getPackagesForUid(sendingUid).orEmpty()
        return packages.contains(packageName)
    }

    private fun handleGetSettings(message: Message) {
        val replyTo = message.replyTo ?: return
        val requestId = message.data?.getString(MediaBridgeContract.Key.REQUEST_ID).orEmpty()
        if (!isSettingsAllowed(message)) {
            sendError(replyTo, requestId, MediaBridgeContract.Status.UNAUTHORIZED, "Settings IPC restricted")
            return
        }
        val snapshot = coordinator.settingsController.getSnapshot()
        val bundle = snapshot.toBundle().apply {
            putString(MediaBridgeContract.Key.REQUEST_ID, requestId)
            putInt(MediaBridgeContract.Key.STATUS, MediaBridgeContract.Status.OK)
        }
        send(replyTo, MediaBridgeContract.ServerMessage.SETTINGS, bundle)
    }

    private fun handleUpdateSettings(message: Message) {
        val replyTo = message.replyTo ?: return
        val data = message.data ?: return
        val requestId = data.getString(MediaBridgeContract.Key.REQUEST_ID).orEmpty()
        if (!isSettingsAllowed(message)) {
            sendError(replyTo, requestId, MediaBridgeContract.Status.UNAUTHORIZED, "Settings IPC restricted")
            return
        }
        val expectedRevision = if (data.containsKey(MediaBridgeContract.Key.EXPECTED_REVISION)) {
            data.getLong(MediaBridgeContract.Key.EXPECTED_REVISION)
        } else null
        val result = coordinator.settingsController.updateSettings(expectedRevision, data)
        if (result.status == MediaBridgeContract.Status.OK && result.snapshot != null) {
            val bundle = result.snapshot.toBundle().apply {
                putString(MediaBridgeContract.Key.REQUEST_ID, requestId)
                putInt(MediaBridgeContract.Key.STATUS, MediaBridgeContract.Status.OK)
            }
            send(replyTo, MediaBridgeContract.ServerMessage.SETTINGS_UPDATED, bundle)
        } else {
            sendError(replyTo, requestId, result.status, result.errorMessage)
        }
    }

    private fun handleRestoreDefaultCatalog(message: Message) {
        val replyTo = message.replyTo ?: return
        val requestId = message.data?.getString(MediaBridgeContract.Key.REQUEST_ID).orEmpty()
        if (!isSettingsAllowed(message)) {
            sendError(replyTo, requestId, MediaBridgeContract.Status.UNAUTHORIZED, "Settings IPC restricted")
            return
        }
        val snapshot = coordinator.settingsController.restoreDefaultCatalog()
        val bundle = snapshot.toBundle().apply {
            putString(MediaBridgeContract.Key.REQUEST_ID, requestId)
            putInt(MediaBridgeContract.Key.STATUS, MediaBridgeContract.Status.OK)
        }
        send(replyTo, MediaBridgeContract.ServerMessage.DEFAULT_CATALOG_RESTORED, bundle)
    }

    private fun handleManageRadioCatalog(message: Message) {
        val replyTo = message.replyTo ?: return
        val data = message.data ?: return
        val requestId = data.getString(MediaBridgeContract.Key.REQUEST_ID).orEmpty()
        if (!isSettingsAllowed(message)) {
            sendError(replyTo, requestId, MediaBridgeContract.Status.UNAUTHORIZED, "Radio catalog IPC restricted")
            return
        }
        val snapshot = try {
            coordinator.settingsController.manageRadioCatalog(
                action = data.getString(MediaBridgeContract.Key.CATALOG_ACTION).orEmpty(),
                catalogId = data.getString(MediaBridgeContract.Key.CATALOG_ID).orEmpty(),
                name = data.getString(MediaBridgeContract.Key.CATALOG_NAME),
                cityKey = data.getString(MediaBridgeContract.Key.CATALOG_CITY_KEY),
            )
        } catch (error: IllegalArgumentException) {
            sendError(replyTo, requestId, MediaBridgeContract.Status.VALIDATION_ERROR,
                error.message ?: "Radio catalog operation rejected")
            return
        }
        val bundle = snapshot.toBundle().apply {
            putString(MediaBridgeContract.Key.REQUEST_ID, requestId)
            putInt(MediaBridgeContract.Key.STATUS, MediaBridgeContract.Status.OK)
        }
        send(replyTo, MediaBridgeContract.ServerMessage.RADIO_CATALOG_MANAGED, bundle)
    }

    /** Writes `[{"key","name","region","stations"}]` for one pack into the client's file. */
    private fun handleGetRadioPackCities(message: Message) {
        val data = message.data ?: return
        val requestId = data.getString(MediaBridgeContract.Key.REQUEST_ID).orEmpty()
        @Suppress("DEPRECATION")
        val pfd = data.getParcelable<android.os.ParcelFileDescriptor>(MediaBridgeContract.Key.FILE_DESCRIPTOR)
        val replyTo = message.replyTo
        if (replyTo == null) {
            runCatching { pfd?.close() }
            return
        }
        if (!isSettingsAllowed(message)) {
            runCatching { pfd?.close() }
            sendError(replyTo, requestId, MediaBridgeContract.Status.UNAUTHORIZED, "Radio catalog IPC restricted")
            return
        }
        if (pfd == null) {
            sendError(replyTo, requestId, MediaBridgeContract.Status.INVALID_REQUEST, "FileDescriptor missing")
            return
        }
        val catalogId = data.getString(MediaBridgeContract.Key.CATALOG_ID).orEmpty()
        try {
            val cities = coordinator.radioCatalogRepository.packCities(catalogId)
            android.os.ParcelFileDescriptor.AutoCloseOutputStream(pfd).use { out ->
                val array = org.json.JSONArray()
                cities.forEach { city ->
                    array.put(org.json.JSONObject().apply {
                        put("key", city.key)
                        put("name", city.name)
                        if (city.country.isNotEmpty()) put("country", city.country)
                        if (city.region.isNotEmpty()) put("region", city.region)
                        put("stations", city.stationCount)
                    })
                }
                out.write(array.toString().toByteArray(Charsets.UTF_8))
            }
            send(
                replyTo,
                MediaBridgeContract.ServerMessage.RADIO_PACK_CITIES,
                Bundle().apply {
                    putString(MediaBridgeContract.Key.REQUEST_ID, requestId)
                    putInt(MediaBridgeContract.Key.STATUS, MediaBridgeContract.Status.OK)
                    putInt(MediaBridgeContract.Key.CATALOG_COUNT, cities.size)
                },
            )
        } catch (error: IllegalArgumentException) {
            runCatching { pfd.close() }
            sendError(replyTo, requestId, MediaBridgeContract.Status.VALIDATION_ERROR,
                error.message ?: "Pack not found")
        } catch (error: Exception) {
            runCatching { pfd.close() }
            Timber.e(error, "Reading radio pack cities failed")
            sendError(replyTo, requestId, MediaBridgeContract.Status.IO_ERROR,
                error.message ?: "Reading radio pack cities failed")
        }
    }

    private fun handleExportMediaBackup(message: Message) {
        val replyTo = message.replyTo ?: return
        val data = message.data ?: return
        val requestId = data.getString(MediaBridgeContract.Key.REQUEST_ID).orEmpty()
        if (!isSettingsAllowed(message)) {
            sendError(replyTo, requestId, MediaBridgeContract.Status.UNAUTHORIZED, "Settings IPC restricted")
            return
        }
        @Suppress("DEPRECATION")
        val pfd = data.getParcelable<android.os.ParcelFileDescriptor>(MediaBridgeContract.Key.FILE_DESCRIPTOR)
        if (pfd == null) {
            sendError(replyTo, requestId, MediaBridgeContract.Status.INVALID_REQUEST, "FileDescriptor missing")
            return
        }
        scope.launch(Dispatchers.IO) {
            try {
                android.os.ParcelFileDescriptor.AutoCloseOutputStream(pfd).use { out ->
                    coordinator.settingsController.exportMediaBackup(out)
                }
                val bundle = Bundle().apply {
                    putString(MediaBridgeContract.Key.REQUEST_ID, requestId)
                    putInt(MediaBridgeContract.Key.STATUS, MediaBridgeContract.Status.OK)
                }
                send(replyTo, MediaBridgeContract.ServerMessage.MEDIA_BACKUP_EXPORTED, bundle)
            } catch (e: Exception) {
                Timber.e(e, "Export media backup failed")
                sendError(replyTo, requestId, MediaBridgeContract.Status.IO_ERROR, e.message ?: "Export failed")
            }
        }
    }

    private fun handleExportRadioCatalog(message: Message) {
        val data = message.data ?: return
        val requestId = data.getString(MediaBridgeContract.Key.REQUEST_ID).orEmpty()
        @Suppress("DEPRECATION")
        val pfd = data.getParcelable<android.os.ParcelFileDescriptor>(MediaBridgeContract.Key.FILE_DESCRIPTOR)
        val replyTo = message.replyTo
        if (replyTo == null) {
            runCatching { pfd?.close() }
            return
        }
        if (!isSettingsAllowed(message)) {
            runCatching { pfd?.close() }
            sendError(replyTo, requestId, MediaBridgeContract.Status.UNAUTHORIZED, "Radio catalog IPC restricted")
            return
        }
        if (pfd == null) {
            sendError(replyTo, requestId, MediaBridgeContract.Status.INVALID_REQUEST, "FileDescriptor missing")
            return
        }
        val catalogId = data.getString(MediaBridgeContract.Key.CATALOG_ID)
            ?.takeIf(String::isNotEmpty)
            ?: coordinator.radioCatalogRepository.getCatalogInfo().activeId
        if (!RadioCatalogRepository.isValidCatalogId(catalogId)) {
            runCatching { pfd.close() }
            sendError(replyTo, requestId, MediaBridgeContract.Status.INVALID_REQUEST, "Invalid catalogId")
            return
        }
        try {
            android.os.ParcelFileDescriptor.AutoCloseOutputStream(pfd).use { out ->
                coordinator.radioCatalogRepository.exportCatalogZip(out, catalogId)
            }
            val info = coordinator.radioCatalogRepository.getCatalogInfo()
            val stationCount = info.catalogs.firstOrNull { it.id == catalogId }?.stationCount
                ?: info.stationCount
            send(
                replyTo,
                MediaBridgeContract.ServerMessage.RADIO_CATALOG_EXPORTED,
                Bundle().apply {
                    putString(MediaBridgeContract.Key.REQUEST_ID, requestId)
                    putInt(MediaBridgeContract.Key.STATUS, MediaBridgeContract.Status.OK)
                    putString(MediaBridgeContract.Key.MESSAGE, "Radio catalog exported")
                    putInt(MediaBridgeContract.Key.CATALOG_STATION_COUNT, stationCount)
                },
            )
        } catch (e: Exception) {
            Timber.e(e, "Export radio catalog failed")
            sendError(replyTo, requestId, MediaBridgeContract.Status.IO_ERROR, e.message ?: "Radio catalog export failed")
        }
    }

    private fun handleImportRadioCatalog(message: Message) {
        val data = message.data ?: return
        val requestId = data.getString(MediaBridgeContract.Key.REQUEST_ID).orEmpty()
        @Suppress("DEPRECATION")
        val pfd = data.getParcelable<android.os.ParcelFileDescriptor>(MediaBridgeContract.Key.FILE_DESCRIPTOR)
        val replyTo = message.replyTo
        if (replyTo == null) {
            runCatching { pfd?.close() }
            return
        }
        if (!isSettingsAllowed(message)) {
            runCatching { pfd?.close() }
            sendError(replyTo, requestId, MediaBridgeContract.Status.UNAUTHORIZED, "Radio catalog IPC restricted")
            return
        }
        if (pfd == null) {
            sendError(replyTo, requestId, MediaBridgeContract.Status.INVALID_REQUEST, "FileDescriptor missing")
            return
        }
        val replaceId = data.getString(MediaBridgeContract.Key.CATALOG_ID)?.takeIf(String::isNotEmpty)
        if (replaceId != null && !RadioCatalogRepository.isValidCatalogId(replaceId)) {
            runCatching { pfd.close() }
            sendError(replyTo, requestId, MediaBridgeContract.Status.INVALID_REQUEST, "Invalid catalogId")
            return
        }
        val catalogName = data.getString(MediaBridgeContract.Key.CATALOG_NAME)
        try {
            val imported = android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd).use { input ->
                coordinator.radioCatalogRepository.importZip(
                    inputStream = input,
                    name = catalogName,
                    replaceId = replaceId,
                ).getOrThrow()
            }
            val count = imported.stationCount
            val snapshot = coordinator.settingsController.onRadioCatalogChanged()
            send(
                replyTo,
                MediaBridgeContract.ServerMessage.RADIO_CATALOG_IMPORTED,
                Bundle().apply {
                    putString(MediaBridgeContract.Key.REQUEST_ID, requestId)
                    putInt(MediaBridgeContract.Key.STATUS, MediaBridgeContract.Status.OK)
                    putString(MediaBridgeContract.Key.MESSAGE, "Radio catalog imported")
                    putInt(MediaBridgeContract.Key.CATALOG_STATION_COUNT, count)
                    putString(MediaBridgeContract.Key.CATALOG_ID, imported.entry.id)
                    putString(MediaBridgeContract.Key.CATALOG_NAME, imported.entry.name)
                    putString(MediaBridgeContract.Key.CATALOG_PACK_ID, imported.entry.packId)
                    putString(MediaBridgeContract.Key.CATALOG_PACK_NAME,
                        if (imported.entry.isPack) imported.entry.name else "")
                    putInt(MediaBridgeContract.Key.CATALOG_COUNT,
                        if (imported.entry.isPack) imported.entry.cityCount else 1)
                    putLong(MediaBridgeContract.Key.SETTINGS_REVISION, snapshot.revision)
                },
            )
        } catch (e: Exception) {
            Timber.e(e, "Import radio catalog failed")
            sendError(replyTo, requestId, MediaBridgeContract.Status.VALIDATION_ERROR, e.message ?: "Radio catalog import failed")
        }
    }

    private fun handlePrepareMediaImport(message: Message) {
        val replyTo = message.replyTo ?: return
        val data = message.data ?: return
        val requestId = data.getString(MediaBridgeContract.Key.REQUEST_ID).orEmpty()
        val operationId = data.getString(MediaBridgeContract.Key.OPERATION_ID).orEmpty()
        if (!isSettingsAllowed(message)) {
            sendError(replyTo, requestId, MediaBridgeContract.Status.UNAUTHORIZED, "Settings IPC restricted")
            return
        }
        if (operationId.isBlank()) {
            sendError(replyTo, requestId, MediaBridgeContract.Status.INVALID_REQUEST, "operationId missing")
            return
        }
        @Suppress("DEPRECATION")
        val pfd = data.getParcelable<android.os.ParcelFileDescriptor>(MediaBridgeContract.Key.FILE_DESCRIPTOR)
        if (pfd == null) {
            sendError(replyTo, requestId, MediaBridgeContract.Status.INVALID_REQUEST, "FileDescriptor missing")
            return
        }
        scope.launch(Dispatchers.IO) {
            try {
                val result = android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd).use { input ->
                    coordinator.settingsController.prepareMediaImport(operationId, input)
                }
                if (result.status == MediaBridgeContract.Status.OK) {
                    val bundle = Bundle().apply {
                        putString(MediaBridgeContract.Key.REQUEST_ID, requestId)
                        putString(MediaBridgeContract.Key.OPERATION_ID, operationId)
                        putString(MediaBridgeContract.Key.STAGING_TOKEN, result.stagingToken)
                        putString(MediaBridgeContract.Key.CATALOG_TYPE, result.catalogMode)
                        putInt(MediaBridgeContract.Key.CATALOG_STATION_COUNT, result.stationCount)
                        putStringArrayList(MediaBridgeContract.Key.IMPORT_PREVIEW, ArrayList(result.warnings))
                        putInt(MediaBridgeContract.Key.STATUS, MediaBridgeContract.Status.OK)
                    }
                    send(replyTo, MediaBridgeContract.ServerMessage.MEDIA_IMPORT_PREPARED, bundle)
                } else {
                    sendError(replyTo, requestId, result.status, result.errorMessage)
                }
            } catch (e: Exception) {
                Timber.e(e, "Prepare media import failed")
                sendError(replyTo, requestId, MediaBridgeContract.Status.IO_ERROR, e.message ?: "Prepare failed")
            }
        }
    }

    private fun handleCommitMediaImport(message: Message) {
        val replyTo = message.replyTo ?: return
        val data = message.data ?: return
        val requestId = data.getString(MediaBridgeContract.Key.REQUEST_ID).orEmpty()
        val operationId = data.getString(MediaBridgeContract.Key.OPERATION_ID).orEmpty()
        val stagingToken = data.getString(MediaBridgeContract.Key.STAGING_TOKEN).orEmpty()
        if (!isSettingsAllowed(message)) {
            sendError(replyTo, requestId, MediaBridgeContract.Status.UNAUTHORIZED, "Settings IPC restricted")
            return
        }
        scope.launch(Dispatchers.IO) {
            val result = coordinator.settingsController.commitMediaImport(operationId, stagingToken)
            if (result.status == MediaBridgeContract.Status.OK && result.snapshot != null) {
                val bundle = result.snapshot.toBundle().apply {
                    putString(MediaBridgeContract.Key.REQUEST_ID, requestId)
                    putString(MediaBridgeContract.Key.OPERATION_ID, operationId)
                    putInt(MediaBridgeContract.Key.STATUS, MediaBridgeContract.Status.OK)
                }
                send(replyTo, MediaBridgeContract.ServerMessage.MEDIA_IMPORT_COMMITTED, bundle)
            } else {
                sendError(replyTo, requestId, result.status, result.errorMessage)
            }
        }
    }

    private fun handleGetImportStatus(message: Message) {
        val replyTo = message.replyTo ?: return
        val data = message.data ?: return
        val requestId = data.getString(MediaBridgeContract.Key.REQUEST_ID).orEmpty()
        val operationId = data.getString(MediaBridgeContract.Key.OPERATION_ID).orEmpty()
        if (!isSettingsAllowed(message)) {
            sendError(replyTo, requestId, MediaBridgeContract.Status.UNAUTHORIZED, "Settings IPC restricted")
            return
        }
        val status = coordinator.settingsController.getImportStatus(operationId)
        val bundle = Bundle().apply {
            putString(MediaBridgeContract.Key.REQUEST_ID, requestId)
            putString(MediaBridgeContract.Key.OPERATION_ID, operationId)
            putString(MediaBridgeContract.Key.IMPORT_STATUS, status)
            putInt(MediaBridgeContract.Key.STATUS, MediaBridgeContract.Status.OK)
        }
        send(replyTo, MediaBridgeContract.ServerMessage.MEDIA_IMPORT_STATUS, bundle)
    }

    private fun handleAbortMediaImport(message: Message) {
        val replyTo = message.replyTo ?: return
        val data = message.data ?: return
        val requestId = data.getString(MediaBridgeContract.Key.REQUEST_ID).orEmpty()
        val operationId = data.getString(MediaBridgeContract.Key.OPERATION_ID).orEmpty()
        if (!isSettingsAllowed(message)) {
            sendError(replyTo, requestId, MediaBridgeContract.Status.UNAUTHORIZED, "Settings IPC restricted")
            return
        }
        coordinator.settingsController.abortMediaImport(operationId)
        val bundle = Bundle().apply {
            putString(MediaBridgeContract.Key.REQUEST_ID, requestId)
            putString(MediaBridgeContract.Key.OPERATION_ID, operationId)
            putInt(MediaBridgeContract.Key.STATUS, MediaBridgeContract.Status.OK)
        }
        send(replyTo, MediaBridgeContract.ServerMessage.MEDIA_IMPORT_ABORTED, bundle)
    }

    private fun sendProtocolError(replyTo: Messenger?, input: Bundle?, version: Int) {
        send(
            replyTo,
            MediaBridgeContract.ServerMessage.ERROR,
            Bundle().apply {
                putInt(MediaBridgeContract.Key.PROTOCOL_VERSION, MediaBridgeContract.PROTOCOL_VERSION)
                putInt(
                    MediaBridgeContract.Key.MIN_PROTOCOL_VERSION,
                    MediaBridgeContract.MIN_PROTOCOL_VERSION,
                )
                putInt(
                    MediaBridgeContract.Key.MAX_PROTOCOL_VERSION,
                    MediaBridgeContract.MAX_PROTOCOL_VERSION,
                )
                putString(
                    MediaBridgeContract.Key.REQUEST_ID,
                    input?.getString(MediaBridgeContract.Key.REQUEST_ID).orEmpty(),
                )
                putInt(MediaBridgeContract.Key.STATUS, MediaBridgeContract.Status.UNSUPPORTED_VERSION)
                putString(MediaBridgeContract.Key.MESSAGE, "unsupported protocolVersion=$version")
            },
        )
    }

    private fun sendError(replyTo: Messenger?, requestId: String, status: Int, message: String) {
        send(
            replyTo,
            MediaBridgeContract.ServerMessage.ERROR,
            Bundle().apply {
                putInt(MediaBridgeContract.Key.PROTOCOL_VERSION, MediaBridgeContract.PROTOCOL_VERSION)
                putString(MediaBridgeContract.Key.REQUEST_ID, requestId)
                putInt(MediaBridgeContract.Key.STATUS, status)
                putString(MediaBridgeContract.Key.MESSAGE, message)
            },
        )
    }

    private fun send(target: Messenger?, what: Int, data: Bundle): Boolean {
        if (target == null) return false
        data.putInt(MediaBridgeContract.Key.PROTOCOL_VERSION, MediaBridgeContract.PROTOCOL_VERSION)
        return try {
            target.send(Message.obtain(null, what).apply { this.data = data })
            true
        } catch (_: RemoteException) {
            false
        }
    }
}
