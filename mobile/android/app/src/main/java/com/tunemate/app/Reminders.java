package com.tunemate.app;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Build;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Calendar;

/**
 * Hobby reminders, scheduled and shown by the app itself.
 *
 * The page hands over the list (ReminderPlugin.schedule); it is kept in
 * SharedPreferences so the alarms can be set again after a reboot. Each
 * reminder is one exact alarm for its next time; when it fires the
 * notification is shown (hobby name, one line, the playlist's cover) and
 * the following occurrence is scheduled.
 *
 * Covers are downloaded when the list is saved, so the notification can
 * show one even if the phone is offline when it fires.
 */
final class Reminders {
    static final String CHANNEL = "hobby-reminders";
    static final String EXTRA_ID = "reminderId";
    static final String EXTRA_PLAYLIST = "reminderPlaylistId";
    static final String EXTRA_ACTION = "reminderAction";
    private static final String PREFS = "tunemate";
    private static final String KEY = "reminders";

    private Reminders() {}

    static JSONArray load(Context context) {
        try {
            return new JSONArray(prefs(context).getString(KEY, "[]"));
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    static void save(Context context, JSONArray list) {
        prefs(context).edit().putString(KEY, list.toString()).apply();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static JSONObject find(Context context, int id) {
        JSONArray list = load(context);
        for (int i = 0; i < list.length(); i++) {
            JSONObject r = list.optJSONObject(i);
            if (r != null && r.optInt("id") == id) return r;
        }
        return null;
    }

    /** Cancel every alarm we set, then set one for each reminder. */
    static void rescheduleAll(Context context, JSONArray previous) {
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        for (int i = 0; previous != null && i < previous.length(); i++) {
            JSONObject r = previous.optJSONObject(i);
            if (r != null) alarms.cancel(alarmIntent(context, r.optInt("id")));
        }
        JSONArray list = load(context);
        for (int i = 0; i < list.length(); i++) {
            JSONObject r = list.optJSONObject(i);
            if (r != null) scheduleNext(context, r);
        }
    }

    /** The next time this reminder is due, from now. */
    static long nextTrigger(JSONObject r) {
        int weekday = r.optInt("weekday", 0);          // 0 = every day, 1 = Sunday .. 7
        Calendar at = Calendar.getInstance();
        at.set(Calendar.HOUR_OF_DAY, r.optInt("hour"));
        at.set(Calendar.MINUTE, r.optInt("minute"));
        at.set(Calendar.SECOND, 0);
        at.set(Calendar.MILLISECOND, 0);
        long now = System.currentTimeMillis();
        if (weekday == 0) {
            if (at.getTimeInMillis() <= now) at.add(Calendar.DAY_OF_YEAR, 1);
        } else {
            int diff = (weekday - at.get(Calendar.DAY_OF_WEEK) + 7) % 7;
            at.add(Calendar.DAY_OF_YEAR, diff);
            if (at.getTimeInMillis() <= now) at.add(Calendar.DAY_OF_YEAR, 7);
        }
        return at.getTimeInMillis();
    }

    static void scheduleNext(Context context, JSONObject r) {
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        PendingIntent pending = alarmIntent(context, r.optInt("id"));
        long when = nextTrigger(r);
        boolean exact = Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms();
        if (exact) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, pending);
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, pending);
        }
    }

    private static PendingIntent alarmIntent(Context context, int id) {
        Intent intent = new Intent(context, ReminderReceiver.class)
            .setAction("com.tunemate.app.REMINDER").putExtra(EXTRA_ID, id);
        return PendingIntent.getBroadcast(context, id, intent,
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    // ------------------------------------------------------------ showing
    static void ensureChannel(Context context) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationChannel channel = new NotificationChannel(
            CHANNEL, "Hobby reminders", NotificationManager.IMPORTANCE_HIGH);
        channel.setDescription("When a hobby starts");
        context.getSystemService(NotificationManager.class).createNotificationChannel(channel);
    }

    static void show(Context context, JSONObject r) {
        ensureChannel(context);
        int id = r.optInt("id");
        Bitmap cover = coverBitmap(context, id);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_tunemate)
            .setColor(0xFFA78BFA)
            .setContentTitle(r.optString("title"))
            .setContentText(r.optString("body"))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(openIntent(context, r, "open", id * 2))
            .addAction(android.R.drawable.ic_media_play, "Play now",
                openIntent(context, r, "play", id * 2 + 1));
        if (cover != null) {
            builder.setLargeIcon(cover)
                .setStyle(new NotificationCompat.BigPictureStyle()
                    .bigPicture(cover)
                    .bigLargeIcon((Bitmap) null));
        }
        Notification notification = builder.build();
        try {
            NotificationManagerCompat.from(context).notify(id, notification);
        } catch (SecurityException ignored) {
            // Notifications are off for the app; nothing to show.
        }
    }

    private static PendingIntent openIntent(Context context, JSONObject r, String action, int code) {
        Intent intent = new Intent(context, MainActivity.class)
            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(EXTRA_ID, r.optInt("id"))
            .putExtra(EXTRA_PLAYLIST, r.optInt("playlistId", 0))
            .putExtra(EXTRA_ACTION, action);
        return PendingIntent.getActivity(context, code, intent,
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    // ------------------------------------------------------------- covers
    private static File coverFile(Context context, int id) {
        File dir = new File(context.getFilesDir(), "covers");
        if (!dir.exists()) dir.mkdirs();
        return new File(dir, id + ".jpg");
    }

    static Bitmap coverBitmap(Context context, int id) {
        File file = coverFile(context, id);
        return file.exists() ? BitmapFactory.decodeFile(file.getAbsolutePath()) : null;
    }

    /** Fetch each reminder's cover now, off the main thread. */
    static void downloadCovers(Context context, JSONArray list) {
        new Thread(() -> {
            for (int i = 0; i < list.length(); i++) {
                JSONObject r = list.optJSONObject(i);
                if (r == null) continue;
                String url = r.optString("cover", "");
                File file = coverFile(context, r.optInt("id"));
                if (url.isEmpty()) { file.delete(); continue; }
                try {
                    HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
                    connection.setConnectTimeout(10000);
                    connection.setReadTimeout(10000);
                    try (InputStream in = connection.getInputStream()) {
                        Bitmap bitmap = BitmapFactory.decodeStream(in);
                        if (bitmap != null) {
                            try (FileOutputStream out = new FileOutputStream(file)) {
                                bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out);
                            }
                        }
                    } finally {
                        connection.disconnect();
                    }
                } catch (Exception ignored) {
                    // No cover this time; the reminder still shows.
                }
            }
        }, "reminder-covers").start();
    }
}
