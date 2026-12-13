package io.github.lswlc33.zeehocoui.ui

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import io.github.lswlc33.zeehocoui.resources.*
import io.github.suqi8.coui.kmp.basic.*
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.theme.COUITheme
import org.jetbrains.compose.resources.stringResource

private fun Color.hex(): String = "#" + (toArgb() and 0xFFFFFF).toString(16).padStart(6, '0')

/**
 * 车机互联入口。iOS 上以 CarPlay 投屏承载（原生接收端在 ios-shell/CarPlay），
 * 不再复用 Android 的 CarLife/Wi-Fi P2P 页面。
 */
@Composable
internal fun CarPlayEntryPage(
    onBack: (() -> Unit)?,
    launch: ((Boolean, Map<String, String>) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val colors = COUITheme.colorScheme
    CouiPage(
        title = stringResource(Res.string.media_cl_title),
        onBack = onBack,
        modifier = modifier,
    ) {
        item("intro") {
            RowsCard {
                item { BasicComponent(title = stringResource(Res.string.carplay_entry_title), summary = stringResource(Res.string.carplay_entry_hint)) }
            }
        }
        item("action") {
            PreferenceCategory(title = stringResource(Res.string.ios_carplay))
            RowsCard {
                item {
                    ArrowPreference(
                        title = stringResource(Res.string.carplay_entry_open),
                        enabled = launch != null,
                        onClick = {
                            launch?.invoke(colors.isDark, mapOf(
                                "page" to colors.backgroundWithCard.hex(),
                                "surface" to colors.card.hex(),
                                "inset" to colors.backgroundWithCard.hex(),
                                "text" to colors.labelPrimary.hex(),
                                "muted" to colors.labelSecondary.hex(),
                                "primary" to colors.primary.hex(),
                            ))
                        },
                    )
                }
            }
        }
    }
}
