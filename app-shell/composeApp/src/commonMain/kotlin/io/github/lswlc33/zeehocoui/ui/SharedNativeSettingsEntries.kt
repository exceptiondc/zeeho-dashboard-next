package io.github.lswlc33.zeehocoui.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.lswlc33.zeehocoui.resources.*
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import org.jetbrains.compose.resources.stringResource

/**
 * Native settings are exposed from their owning pages; the app settings sheet keeps this slot empty.
 */
@Composable
internal fun SharedNativeSettingsEntries(
    widgetsAvailable: Boolean,
    onOpen: (String) -> Unit,
) = Unit
