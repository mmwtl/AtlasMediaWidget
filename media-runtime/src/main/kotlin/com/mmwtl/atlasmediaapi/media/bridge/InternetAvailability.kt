package com.mmwtl.atlasmediaapi.media.bridge

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object InternetAvailability {
    suspend fun isReachable(): Boolean = withContext(Dispatchers.IO) {
        try {
            val connection = URL("https://ya.ru/").openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "HEAD"
                connection.useCaches = false
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 3_000
                connection.readTimeout = 3_000
                // As in AtlasLauncher, any non-server-error response proves reachability.
                connection.responseCode in 200..499
            } finally {
                connection.disconnect()
            }
        } catch (_: IOException) {
            false
        }
    }

    // Diagnostic only. The head unit can report validation before a request succeeds.
    fun isValidated(context: Context): Boolean = runCatching {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val capabilities = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }.getOrDefault(false)
}
