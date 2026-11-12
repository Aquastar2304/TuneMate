package com.tunemate.app;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/**
 * The bridge between the web player and PlaybackService.
 *
 * The page calls update() whenever the track or play state changes; this
 * keeps a foreground service and media notification in step with it, so
 * Android does not stop the music when the app is in the background.
 * Buttons pressed in the notification, on the lock screen or on
 * headphones come back to the page as "remote" events.
 */
@CapacitorPlugin(name = "NativePlayer")
public class NativePlayerPlugin extends Plugin {
    private static NativePlayerPlugin current;

    @Override
    public void load() {
        current = this;
    }

    @PluginMethod
    public void update(PluginCall call) {
        Context context = getContext();
        boolean playing = Boolean.TRUE.equals(call.getBoolean("playing", false));
        String title = call.getString("title", "");
        String artist = call.getString("artist", "");
        String cover = call.getString("cover", null);

        PlaybackService running = PlaybackService.instance;
        if (running != null) {
            getActivity().runOnUiThread(() -> running.show(playing, title, artist, cover));
        } else if (playing) {
            // Started only once something actually plays; the user has
            // just pressed play, so the app is in the foreground.
            Intent intent = new Intent(context, PlaybackService.class)
                .setAction(PlaybackService.ACTION_UPDATE)
                .putExtra("playing", true)
                .putExtra("title", title)
                .putExtra("artist", artist)
                .putExtra("cover", cover);
            ContextCompat.startForegroundService(context, intent);
            askForNotificationsOnce();
        }
        call.resolve();
    }

    @PluginMethod
    public void stop(PluginCall call) {
        getContext().stopService(new Intent(getContext(), PlaybackService.class));
        call.resolve();
    }

    /** A notification or headset button, forwarded to the page. */
    static boolean remote(String action) {
        NativePlayerPlugin plugin = current;
        if (plugin == null || plugin.getBridge() == null) return false;
        JSObject data = new JSObject();
        data.put("action", action);
        plugin.notifyListeners("remote", data);
        return true;
    }

    /** Android 13+ hides the media notification without this; ask once. */
    private void askForNotificationsOnce() {
        if (Build.VERSION.SDK_INT < 33) return;
        Context context = getContext();
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED) return;
        SharedPreferences prefs = context.getSharedPreferences("tunemate", Context.MODE_PRIVATE);
        if (prefs.getBoolean("asked_notifications", false)) return;
        prefs.edit().putBoolean("asked_notifications", true).apply();
        ActivityCompat.requestPermissions(getActivity(),
            new String[] { Manifest.permission.POST_NOTIFICATIONS }, 7001);
    }
}
