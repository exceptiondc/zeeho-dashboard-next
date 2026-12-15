package io.github.lswlc33.zeehocoui.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.lswlc33.zeehocoui.resources.*
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import org.jetbrains.compose.resources.stringResource

/** The host chooses the renderer once per controller. Only the next launch's selection can change. */
internal class ParallelRenderingPreference(val active: Boolean, private val persist: (Boolean) -> Unit) {
    var selected by mutableStateOf(active)
        private set

    fun select(enabled: Boolean) {
        if (selected == enabled) return
        persist(enabled)
        selected = enabled
    }
}

internal val LocalParallelRenderingPreference = staticCompositionLocalOf<ParallelRenderingPreference?> { null }

@Composable
internal fun SharedNativeSettingsEntries(
    widgetsAvailable: Boolean,
    onOpen: (String) -> Unit,
) {
    val rendering = LocalParallelRenderingPreference.current ?: return
    Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(top = 10.dp)) {
        CardListGroup {
            item {
                val summary = when {
                    rendering.active && !rendering.selected -> Res.string.ios_parallel_rendering_pending_off
                    !rendering.active && rendering.selected -> Res.string.ios_parallel_rendering_pending_on
                    rendering.active -> Res.string.ios_parallel_rendering_on
                    else -> Res.string.ios_parallel_rendering_off
                }
                SwitchPreference(
                    title = stringResource(Res.string.ios_parallel_rendering),
                    summary = stringResource(summary),
                    checked = rendering.selected,
                    onCheckedChange = rendering::select,
                )
            }
        }
    }
}
