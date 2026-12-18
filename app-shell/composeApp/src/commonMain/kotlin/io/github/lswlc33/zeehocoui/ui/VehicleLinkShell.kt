package io.github.lswlc33.zeehocoui.ui

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** Shared vehicle link structure: startup, projection to the vehicle, then logs. */
@Composable
internal fun VehicleLinkShell(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {},
    overlays: @Composable () -> Unit = {},
    snackbarHostState: io.github.suqi8.coui.kmp.basic.SnackbarHostState? = null,
    startup: LazyListScope.() -> Unit = {},
    projection: LazyListScope.() -> Unit = {},
    logs: LazyListScope.() -> Unit = {},
) {
    CouiPage(title = title, onBack = onBack, modifier = modifier, actions = actions, overlays = overlays, snackbarHostState = snackbarHostState) {
        startup()
        projection()
        logs()
    }
}
