package com.tunemate.app.ui.screens.record

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.tunemate.app.core.auth.SessionState
import com.tunemate.app.record.RecordViewModel
import com.tunemate.app.ui.LocalAppContainer

/**
 * The Record flow's ViewModel for the signed-in user, shared by RecordScreen and
 * RecordReviewScreen (activity scope, keyed by user id so another account never sees it).
 * Null while signed out.
 */
@Composable
internal fun rememberRecordViewModel(): RecordViewModel? {
    val container = LocalAppContainer.current
    val session by container.session.state.collectAsState()
    val userId = (session as? SessionState.SignedIn)?.session?.userId ?: return null
    return viewModel(
        key = "record-$userId",
        factory = viewModelFactory { initializer { RecordViewModel(container, userId) } },
    )
}
