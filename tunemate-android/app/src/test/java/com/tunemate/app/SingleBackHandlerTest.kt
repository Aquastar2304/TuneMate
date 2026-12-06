package com.tunemate.app

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Guards the navigation contract: exactly one back handler in the app, in AppScaffold.kt (a
 * `BackHandler` or a `PredictiveBackHandler`, never both), and no other back callbacks or
 * window-based dialogs/sheets anywhere in src/main.
 */
class SingleBackHandlerTest {
    private val root = listOf(File("src/main/java"), File("app/src/main/java")).first { it.exists() }

    /** The two allowed root handlers; "PredictiveBackHandler(" must not also count as "BackHandler(". */
    private val handlerPatterns = listOf(Regex("(?<![A-Za-z])BackHandler\\("), Regex("PredictiveBackHandler\\("))

    private val forbidden = listOf(
        "OnBackPressedCallback", "onBackPressedDispatcher", "OnBackInvokedCallback", "OnBackAnimationCallback",
        "addCallback(", "android.app.Dialog", "AlertDialog(", "ModalBottomSheet", "BasicAlertDialog",
        "androidx.compose.ui.window.Dialog", "androidx.compose.ui.window.Popup", "activity.finish()", "this.finish()",
    )

    @Test fun onlyAppScaffoldHandlesBack() {
        val offenders = mutableListOf<String>()
        var rootHandlers = 0
        root.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { file ->
            val code = file.readLines().filterNot { it.trimStart().startsWith("*") || it.trimStart().startsWith("//") || it.trimStart().startsWith("/**") }
                .joinToString("\n")
            // A bare finish() call (Activity.finish) is forbidden too: Back never destroys the app.
            if (Regex("(^|[^.\\w])finish\\(\\)").containsMatchIn(code)) offenders += "${file.name}: finish()"
            forbidden.forEach { token ->
                if (code.contains(token)) offenders += "${file.name}: $token"
            }
            val handlers = handlerPatterns.sumOf { it.findAll(code).count() }
            if (handlers == 0) return@forEach
            if (file.name == "AppScaffold.kt") rootHandlers += handlers else offenders += "${file.name}: back handler"
        }
        assertTrue("Forbidden back/dialog APIs: $offenders", offenders.isEmpty())
        assertTrue("AppScaffold must have exactly one BackHandler or PredictiveBackHandler (found $rootHandlers)", rootHandlers == 1)
    }

    @Test fun patternsTellTheTwoHandlersApart() {
        val plain = "BackHandler(enabled = true) { }"
        val predictive = "PredictiveBackHandler(enabled = true) { }"
        assertTrue(handlerPatterns[0].findAll(plain).count() == 1 && handlerPatterns[1].findAll(plain).count() == 0)
        assertTrue(handlerPatterns[0].findAll(predictive).count() == 0 && handlerPatterns[1].findAll(predictive).count() == 1)
    }
}
