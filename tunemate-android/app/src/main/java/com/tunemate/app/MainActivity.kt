package com.tunemate.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.tunemate.app.navigation.DeepLink
import com.tunemate.app.navigation.LaunchLinks
import com.tunemate.app.core.prefs.LaunchToken
import com.tunemate.app.ui.AppScaffold
import com.tunemate.app.ui.theme.TuneMateTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * The single Activity (launchMode singleTop). A genuine launch (savedInstanceState == null) builds
 * the back stack from the launching intent BEFORE the first composition: [Home], or
 * [Home, destination] for a deep link / notification ("Play now" also autoplays, only from the
 * app's own notifications). A relaunch from Recents is a plain launch. A recreation restores the
 * saved stack. onNewIntent navigates single-top. Back is handled by the one root
 * BackHandler inside AppScaffold; Exit = moveTaskToBack(true), never finish().
 */
class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        val container = (application as TuneMateApp).container
        val genuineLaunch = savedInstanceState == null
        val link = if (genuineLaunch) linkOf(intent) else null
        // Opened from a link or a notification: go straight there, no launch intro.
        if (link != null) com.tunemate.app.ui.LaunchIntroGate.skip()
        viewModel.initialize(genuineLaunch, link)
        if (genuineLaunch) reportReminderOpened(intent)
        // The link has been used: a later recreation must not see it again.
        if (genuineLaunch) intent.removeExtra(LaunchToken.EXTRA)

        splash.setKeepOnScreenCondition { !viewModel.ready.value }

        setContent {
            TuneMateTheme {
                AppScaffold(
                    container = container,
                    navigator = viewModel.navigator,
                    onExit = { moveTaskToBack(true) },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        linkOf(intent)?.let(viewModel::onNewLink)
        reportReminderOpened(intent)
        intent.removeExtra(LaunchToken.EXTRA)
    }

    private fun isTrusted(intent: Intent): Boolean = LaunchToken.matches(this, intent.getStringExtra(LaunchToken.EXTRA))

    /** Intent → DeepLink (see [LaunchLinks]: Recents relaunches are plain, "Play now" needs trust). */
    private fun linkOf(intent: Intent?): DeepLink? {
        if (intent == null) return null
        return LaunchLinks.resolve(intent.action, intent.dataString, intent.flags, isTrusted(intent))
    }

    /** Opening a reminder (tap or "Play now") counts as "accepted" for the server's metric. */
    private fun reportReminderOpened(intent: Intent) {
        val hobbyId = intent.getLongExtra(EXTRA_REMINDER_HOBBY, 0L)
        if (!LaunchLinks.reportsReminder(intent.flags, isTrusted(intent), hobbyId)) return
        intent.removeExtra(EXTRA_REMINDER_HOBBY)
        // autoCancel only covers a tap on the body; "Play now" is an action, so clear it here.
        // Otherwise a later swipe would count as a dismissal and start the 2-hour cooldown.
        androidx.core.app.NotificationManagerCompat.from(this)
            .cancel(com.tunemate.app.notifications.ReminderReceiver.notificationId(hobbyId))
        val container = (application as TuneMateApp).container
        container.appScope.launch(Dispatchers.IO) {
            runCatching { container.api.notificationFeedback(hobbyId, "accepted") }
        }
    }

    companion object {
        const val EXTRA_REMINDER_HOBBY = "tm.reminderHobby"
    }
}
