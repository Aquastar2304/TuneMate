package com.tunemate.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.support.v4.media.MediaMetadataCompat;
import android.support.v4.media.session.MediaSessionCompat;
import android.support.v4.media.session.PlaybackStateCompat;

import androidx.core.app.NotificationCompat;
import androidx.core.app.ServiceCompat;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Keeps playback alive in the background and shows the media controls:
 * the notification, the lock screen, and headset buttons.
 *
 * The audio itself still plays in the web view; this service is what tells
 * Android that a music app is playing, so it is not suspended or killed,
 * and it relays control presses back to the page (NativePlayerPlugin).
 */
public class PlaybackService extends Service {
    static final String ACTION_UPDATE = "com.tunemate.app.UPDATE";
    static final String ACTION_REMOTE = "com.tunemate.app.REMOTE";
    static final String ACTION_DISMISS = "com.tunemate.app.DISMISS";
    private static final String CHANNEL = "playback";
    private static final int NOTIFICATION_ID = 1;

    static PlaybackService instance;

    private final Handler main = new Handler(Looper.getMainLooper());
    private MediaSessionCompat session;
    private boolean playing;
    private String title = "";
    private String artist = "";
    private String coverUrl;
    private Bitmap cover;

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;

        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(
                CHANNEL, "Now playing", NotificationManager.IMPORTANCE_LOW);
            channel.setShowBadge(false);
            channel.setDescription("Playback controls while music is playing");
            getSystemService(NotificationManager.class).createNotificationChannel(channel);
        }

        session = new MediaSessionCompat(this, "TuneMate");
        session.setCallback(new MediaSessionCompat.Callback() {
            @Override public void onPlay() { send("toggle"); }
            @Override public void onPause() { send("toggle"); }
            @Override public void onSkipToNext() { send("next"); }
            @Override public void onSkipToPrevious() { send("previous"); }
            @Override public void onStop() { send("pause"); }
        });
        session.setActive(true);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_UPDATE.equals(action)) {
            show(intent.getBooleanExtra("playing", false),
                 intent.getStringExtra("title"), intent.getStringExtra("artist"),
                 intent.getStringExtra("cover"));
        } else if (ACTION_REMOTE.equals(action)) {
            send(intent.getStringExtra("command"));
        } else if (ACTION_DISMISS.equals(action)) {
            stopSelf();
        } else {
            render();     // restarted by the system: keep the promise to show a notification
        }
        return START_NOT_STICKY;
    }

    /** Called with the page's current state. Runs on the main thread. */
    void show(boolean playing, String title, String artist, String coverUrl) {
        this.playing = playing;
        this.title = title == null ? "" : title;
        this.artist = artist == null ? "" : artist;
        if (coverUrl != null && !coverUrl.equals(this.coverUrl)) {
            this.coverUrl = coverUrl;
            this.cover = null;
            loadCover(coverUrl);
        }
        render();
    }

    private void send(String command) {
        if (command == null) return;
        // If the app's page is gone, there is nothing left to control.
        if (!NativePlayerPlugin.remote(command)) stopSelf();
    }

    private void render() {
        session.setMetadata(new MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, title)
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, artist)
            .putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, cover)
            .build());
        session.setPlaybackState(new PlaybackStateCompat.Builder()
            .setActions(PlaybackStateCompat.ACTION_PLAY_PAUSE
                | PlaybackStateCompat.ACTION_PLAY | PlaybackStateCompat.ACTION_PAUSE
                | PlaybackStateCompat.ACTION_SKIP_TO_NEXT
                | PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS)
            .setState(playing ? PlaybackStateCompat.STATE_PLAYING : PlaybackStateCompat.STATE_PAUSED,
                PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, 1f)
            .build());

        Notification notification = build();
        if (playing) {
            int type = Build.VERSION.SDK_INT >= 29
                ? ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK : 0;
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type);
        } else {
            // Paused: the notification stays, but can be swiped away,
            // which stops the service (the delete intent).
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH);
            getSystemService(NotificationManager.class).notify(NOTIFICATION_ID, notification);
        }
    }

    private Notification build() {
        Intent open = getPackageManager().getLaunchIntentForPackage(getPackageName());
        PendingIntent openApp = PendingIntent.getActivity(this, 0, open,
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        return new NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_tunemate)
            .setContentTitle(title)
            .setContentText(artist)
            .setLargeIcon(cover)
            .setContentIntent(openApp)
            .setDeleteIntent(service(ACTION_DISMISS, null, 10))
            .setOngoing(playing)
            .setSilent(true)
            .setShowWhen(false)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .addAction(android.R.drawable.ic_media_previous, "Previous",
                service(ACTION_REMOTE, "previous", 11))
            .addAction(playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play,
                playing ? "Pause" : "Play", service(ACTION_REMOTE, "toggle", 12))
            .addAction(android.R.drawable.ic_media_next, "Next",
                service(ACTION_REMOTE, "next", 13))
            .setStyle(new androidx.media.app.NotificationCompat.MediaStyle()
                .setMediaSession(session.getSessionToken())
                .setShowActionsInCompactView(0, 1, 2))
            .build();
    }

    private PendingIntent service(String action, String command, int code) {
        Intent intent = new Intent(this, PlaybackService.class).setAction(action);
        if (command != null) intent.putExtra("command", command);
        return PendingIntent.getService(this, code, intent,
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** Fetch the cover off the main thread; redraw if it is still current. */
    private void loadCover(String url) {
        new Thread(() -> {
            Bitmap bitmap = null;
            try {
                HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
                connection.setConnectTimeout(8000);
                connection.setReadTimeout(8000);
                try (InputStream in = connection.getInputStream()) {
                    bitmap = BitmapFactory.decodeStream(in);
                } finally {
                    connection.disconnect();
                }
            } catch (Exception ignored) {
                // No cover: the notification simply shows without one.
            }
            Bitmap loaded = bitmap;
            main.post(() -> {
                if (instance == this && url.equals(coverUrl) && loaded != null) {
                    cover = loaded;
                    render();
                }
            });
        }, "cover").start();
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        // Swiping the app away closes its page, and with it the audio.
        stopSelf();
    }

    @Override
    public void onDestroy() {
        instance = null;
        session.setActive(false);
        session.release();
        getSystemService(NotificationManager.class).cancel(NOTIFICATION_ID);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
