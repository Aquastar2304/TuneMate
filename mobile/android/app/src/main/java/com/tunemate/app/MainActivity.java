package com.tunemate.app;

import android.os.Bundle;

import com.getcapacitor.BridgeActivity;

/**
 * The app window: a full-screen web view showing the live TuneMate site
 * (capacitor.config.json), with no browser around it.
 *
 * NativePlayerPlugin is registered before the bridge starts, so the page
 * can hand playback state to the native media notification.
 */
public class MainActivity extends BridgeActivity {
    @Override
    public void onCreate(Bundle savedInstanceState) {
        registerPlugin(NativePlayerPlugin.class);
        registerPlugin(ReminderPlugin.class);
        super.onCreate(savedInstanceState);
        // "Play now" on a hobby reminder starts the music straight away; a
        // web view otherwise waits for a tap inside the page first.
        getBridge().getWebView().getSettings().setMediaPlaybackRequiresUserGesture(false);
    }
}
