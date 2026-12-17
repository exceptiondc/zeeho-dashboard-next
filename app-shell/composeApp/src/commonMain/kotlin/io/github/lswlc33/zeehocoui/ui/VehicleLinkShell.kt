package io.github.lswlc33.zeehocoui.ui

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** Shared vehicle link structure; platform adapters provide status, preview, controls and logs. */
@Composable
internal fun VehicleLinkShell(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {},
    overlays: @Composable () -> Unit = {},
    snackbarHostState: io.github.suqi8.coui.kmp.basic.SnackbarHostState? = null,
    status: LazyListScope.() -> Unit = {},
    preview: LazyListScope.() -> Unit = {},
    session: LazyListScope.() -> Unit = {},
    logs: LazyListScope.() -> Unit = {},
    content: LazyListScope.() -> Unit = {},
) {
    CouiPage(title = title, onBack = onBack, modifier = modifier, actions = actions, overlays = overlays, snackbarHostState = snackbarHostState) {
        status()
        preview()
        session()
        content()
        logs()
    }
}
