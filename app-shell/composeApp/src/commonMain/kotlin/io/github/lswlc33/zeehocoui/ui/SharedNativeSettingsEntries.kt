package io.github.lswlc33.zeehocoui.ui

import androidx.compose.runtime.Composable

/** No renderer preference is exposed; platform render mode is fixed at controller creation. */
@Suppress("UNUSED_PARAMETER")
@Composable
internal fun SharedNativeSettingsEntries(widgetsAvailable: Boolean, onOpen: (String) -> Unit) { }
