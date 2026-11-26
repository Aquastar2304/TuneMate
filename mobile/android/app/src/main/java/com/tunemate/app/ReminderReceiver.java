package com.tunemate.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import org.json.JSONObject;

/**
 * A reminder's alarm going off: show it, then set the next one.
 *
 * Also hears the phone restarting, the app being updated, and the clock or
 * time zone changing, and sets every alarm again, since Android forgets
 * alarms on a reboot and a time change moves when "6:00" is.
 */
public class ReminderReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if ("com.tunemate.app.REMINDER".equals(action)) {
            int id = intent.getIntExtra(Reminders.EXTRA_ID, -1);
            JSONObject reminder = Reminders.find(context, id);
            if (reminder == null) return;              // removed since it was set
            Reminders.show(context, reminder);
            Reminders.scheduleNext(context, reminder);
        } else {
            // BOOT_COMPLETED, MY_PACKAGE_REPLACED, TIME_SET, TIMEZONE_CHANGED
            Reminders.rescheduleAll(context, null);
        }
    }
}
