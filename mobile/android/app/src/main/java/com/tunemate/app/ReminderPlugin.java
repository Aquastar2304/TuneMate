package com.tunemate.app;

import android.Manifest;
import android.content.Intent;
import android.os.Build;

import androidx.core.app.NotificationManagerCompat;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.PermissionState;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * The page's door to hobby reminders (Reminders.java does the work).
 *
 *   permission()        "granted" | "denied" | "default"
 *   requestPermission() asks Android (13+) to allow notifications
 *   schedule({reminders: [{id, title, body, cover, playlistId, weekday,
 *             hour, minute}]})  replaces every reminder with this list
 *
 * Opening a reminder (tap, or Play now) is reported to the page as a
 * "reminderOpened" event with {playlistId, action}, kept until the page
 * listens, so a tap that cold-starts the app is not lost.
 */
@CapacitorPlugin(
    name = "Reminders",
    permissions = @Permission(alias = "notifications",
                              strings = { Manifest.permission.POST_NOTIFICATIONS }))
public class ReminderPlugin extends Plugin {

    @Override
    public void load() {
        Reminders.ensureChannel(getContext());
        Intent intent = getActivity().getIntent();
        if (intent != null) report(intent);
    }

    @Override
    protected void handleOnNewIntent(Intent intent) {
        super.handleOnNewIntent(intent);
        report(intent);
    }

    private void report(Intent intent) {
        if (!intent.hasExtra(Reminders.EXTRA_ID)) return;
        JSObject data = new JSObject();
        int playlist = intent.getIntExtra(Reminders.EXTRA_PLAYLIST, 0);
        data.put("playlistId", playlist == 0 ? null : playlist);
        data.put("action", intent.getStringExtra(Reminders.EXTRA_ACTION));
        intent.removeExtra(Reminders.EXTRA_ID);          // report it once
        notifyListeners("reminderOpened", data, true);
    }

    private String state() {
        boolean enabled = NotificationManagerCompat.from(getContext()).areNotificationsEnabled();
        if (Build.VERSION.SDK_INT < 33) return enabled ? "granted" : "denied";
        PermissionState p = getPermissionState("notifications");
        if (p == PermissionState.GRANTED && enabled) return "granted";
        if (p == PermissionState.DENIED) return "denied";
        return "default";
    }

    @PluginMethod
    public void permission(PluginCall call) {
        JSObject result = new JSObject();
        result.put("state", state());
        call.resolve(result);
    }

    @PluginMethod
    public void requestPermission(PluginCall call) {
        if (Build.VERSION.SDK_INT >= 33
                && getPermissionState("notifications") != PermissionState.GRANTED) {
            requestPermissionForAlias("notifications", call, "permissionAnswered");
        } else {
            permission(call);
        }
    }

    @PermissionCallback
    private void permissionAnswered(PluginCall call) {
        permission(call);
    }

    @PluginMethod
    public void schedule(PluginCall call) {
        JSArray given = call.getArray("reminders", new JSArray());
        JSONArray previous = Reminders.load(getContext());
        JSONArray list = new JSONArray();
        try {
            for (int i = 0; i < given.length(); i++) {
                JSONObject r = given.getJSONObject(i);
                if (r.has("id") && r.has("hour") && r.has("minute")) list.put(r);
            }
        } catch (Exception e) {
            call.reject("Bad reminder list", e);
            return;
        }
        Reminders.save(getContext(), list);
        Reminders.rescheduleAll(getContext(), previous);
        Reminders.downloadCovers(getContext(), list);
        JSObject result = new JSObject();
        result.put("scheduled", list.length());
        call.resolve(result);
    }
}
