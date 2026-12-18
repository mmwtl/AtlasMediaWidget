package com.mmwtl.atlasmediawidget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import android.content.Intent;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public class LauncherMediaCommandReceiverTest {
    @Test public void acceptsOnlyContractCommands() {
        assertEquals("PLAY_PAUSE", LauncherMediaCommandReceiver.command("PLAY_PAUSE"));
        assertEquals("NEXT", LauncherMediaCommandReceiver.command("NEXT"));
        assertEquals("PREVIOUS", LauncherMediaCommandReceiver.command("PREVIOUS"));
        assertEquals("OPEN", LauncherMediaCommandReceiver.command("OPEN"));
        assertEquals("SEEK_TO", LauncherMediaCommandReceiver.command("SEEK_TO"));
        assertNull(LauncherMediaCommandReceiver.command(null));
        assertNull(LauncherMediaCommandReceiver.command(""));
        assertNull(LauncherMediaCommandReceiver.command("next"));
        assertNull(LauncherMediaCommandReceiver.command("open"));
        assertNull(LauncherMediaCommandReceiver.command("seek_to"));
        assertNull(LauncherMediaCommandReceiver.command("PLAY"));
        assertNull(LauncherMediaCommandReceiver.command("SET_SOURCE"));
    }

    @Test public void validatesSeekPositionExtraStrictly() {
        assertEquals(-1L, LauncherMediaCommandReceiver.seekPosition(null));
        assertEquals(-1L, LauncherMediaCommandReceiver.seekPosition(new Intent()));
        assertEquals(-1L, LauncherMediaCommandReceiver.seekPosition(
                new Intent().putExtra(LauncherMediaCommandReceiver.EXTRA_POSITION_MS, -1L)));
        assertEquals(-1L, LauncherMediaCommandReceiver.seekPosition(
                new Intent().putExtra(LauncherMediaCommandReceiver.EXTRA_POSITION_MS, -5_000L)));
        assertEquals(-1L, LauncherMediaCommandReceiver.seekPosition(
                new Intent().putExtra(LauncherMediaCommandReceiver.EXTRA_POSITION_MS, "1000")));
        assertEquals(-1L, LauncherMediaCommandReceiver.seekPosition(
                new Intent().putExtra(LauncherMediaCommandReceiver.EXTRA_POSITION_MS, 1000)));
        assertEquals(0L, LauncherMediaCommandReceiver.seekPosition(
                new Intent().putExtra(LauncherMediaCommandReceiver.EXTRA_POSITION_MS, 0L)));
        assertEquals(42_500L, LauncherMediaCommandReceiver.seekPosition(
                new Intent().putExtra(LauncherMediaCommandReceiver.EXTRA_POSITION_MS, 42_500L)));
    }

    @Test public void reportsTheCommandActuallySent() {
        assertEquals("PAUSE", LauncherMediaCommandReceiver.reported("TOGGLE", true));
        assertEquals("PLAY", LauncherMediaCommandReceiver.reported("TOGGLE", false));
        assertEquals("PLAY", LauncherMediaCommandReceiver.reported("PLAY", true));
        assertEquals("PAUSE", LauncherMediaCommandReceiver.reported("PAUSE", false));
        assertEquals("NEXT", LauncherMediaCommandReceiver.reported("NEXT", true));
        assertEquals("PREVIOUS", LauncherMediaCommandReceiver.reported("PREVIOUS", false));
        assertEquals("OPEN", LauncherMediaCommandReceiver.reported("OPEN", true));
        assertEquals("OPEN", LauncherMediaCommandReceiver.reported("OPEN", false));
        assertEquals("SEEK_TO", LauncherMediaCommandReceiver.reported("SEEK_TO", true));
        assertEquals("SEEK_TO", LauncherMediaCommandReceiver.reported("SEEK_TO", false));
    }
}
