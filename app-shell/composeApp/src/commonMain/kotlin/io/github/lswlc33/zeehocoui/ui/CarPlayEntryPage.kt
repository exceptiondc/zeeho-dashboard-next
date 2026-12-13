package io.github.lswlc33.zeehocoui.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.lswlc33.zeehocoui.resources.*
import io.github.suqi8.coui.kmp.basic.*
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.theme.COUITheme
import org.jetbrains.compose.resources.stringResource

private fun Color.hex(): String = "#" + (toArgb() and 0xFFFFFF).toString(16).padStart(6, '0')

/** 车机互联页交给原生接收端的动作 id；与接收端委托（iOS IosCarPlayDelegate.openCarPlayAction）保持一致。 */
internal object CarPlayAction {
    const val START = "start"
    const val STOP = "stop"
    const val WIFI = "wifi"
    const val SYSTEM_WIFI = "systemWifi"
    const val OBD = "obd"
    const val MARKET = "market"
}

/**
 * 车机互联入口，与 Android 的 CarLife 页等价：
 * 连接状态卡、开始/停止投屏、Wi-Fi 二维码扫描、系统 Wi-Fi 设置、OBD 设置、应用市场、说明与日志占位。
 *
 * 本页不持有连接或投屏状态：打开接收端走 [launch]，其余按钮把 [CarPlayAction] 的 kind 交给 [action]，
 * 实时连接进度、画面与运行日志都在原生接收端内显示。两个回调为空时（例如未接线车机互联的平台）
 * 对应控件保持禁用。
 */
@Composable
internal fun CarPlayEntryPage(
    onBack: (() -> Unit)?,
    launch: ((Boolean, Map<String, String>) -> Unit)?,
    action: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = COUITheme.colorScheme
    val linked = launch != null || action != null
    fun run(kind: String) { action?.invoke(kind) }
    CouiPage(
        title = stringResource(Res.string.media_cl_title),
        onBack = onBack,
        modifier = modifier,
    ) {
        item("status") {
            PreferenceCategory(title = stringResource(Res.string.carplay_link_status))
            RowsCard {
                item {
                    BasicComponent(
                        title = stringResource(Res.string.carplay_entry_title),
                        summary = stringResource(if (linked) Res.string.carplay_link_ready else Res.string.carplay_link_missing),
                    )
                }
                item {
                    BasicComponent(
                        title = stringResource(Res.string.carplay_link_live),
                        summary = stringResource(Res.string.carplay_link_live_hint),
                    )
                }
            }
        }
        item("receiver") {
            PreferenceCategory(title = stringResource(Res.string.carplay_link_receiver))
            RowsCard {
                item {
                    ArrowPreference(
                        title = stringResource(Res.string.carplay_entry_open),
                        summary = stringResource(Res.string.carplay_link_open_hint),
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
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(
                    onClick = { run(CarPlayAction.START) },
                    enabled = action != null,
                    modifier = Modifier.weight(1f),
                    minWidth = 0.dp,
                    minHeight = 48.dp,
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) { Text(stringResource(Res.string.carplay_link_start)) }
                Button(
                    onClick = { run(CarPlayAction.STOP) },
                    enabled = action != null,
                    modifier = Modifier.weight(1f),
                    minWidth = 0.dp,
                    minHeight = 48.dp,
                    colors = ButtonDefaults.buttonColors(),
                ) { Text(stringResource(Res.string.carplay_link_stop)) }
            }
        }
        item("network") {
            PreferenceCategory(title = stringResource(Res.string.carplay_link_network))
            RowsCard {
                item {
                    ArrowPreference(
                        title = stringResource(Res.string.carplay_link_wifi),
                        summary = stringResource(Res.string.carplay_link_wifi_hint),
                        enabled = action != null,
                        onClick = { run(CarPlayAction.WIFI) },
                    )
                }
                item {
                    ArrowPreference(
                        title = stringResource(Res.string.carplay_link_system_wifi),
                        summary = stringResource(Res.string.carplay_link_system_wifi_hint),
                        enabled = action != null,
                        onClick = { run(CarPlayAction.SYSTEM_WIFI) },
                    )
                }
            }
        }
        item("tools") {
            PreferenceCategory(title = stringResource(Res.string.carplay_link_tools))
            RowsCard {
                item {
                    ArrowPreference(
                        title = stringResource(Res.string.carplay_link_obd),
                        summary = stringResource(Res.string.carplay_link_obd_hint),
                        enabled = action != null,
                        onClick = { run(CarPlayAction.OBD) },
                    )
                }
                item {
                    ArrowPreference(
                        title = stringResource(Res.string.carplay_link_market),
                        summary = stringResource(Res.string.carplay_link_market_hint),
                        enabled = action != null,
                        onClick = { run(CarPlayAction.MARKET) },
                    )
                }
            }
        }
        item("notes") {
            PreferenceCategory(title = stringResource(Res.string.carplay_link_notes))
            RowsCard {
                item { BasicComponent(summary = stringResource(Res.string.carplay_entry_hint)) }
                item { BasicComponent(summary = stringResource(Res.string.carplay_link_notes_body)) }
            }
        }
        item("logs") {
            PreferenceCategory(title = stringResource(Res.string.carplay_link_log))
            Card(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp),
                cornerRadius = 18.dp,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(COUITheme.colorScheme.labelTertiary.copy(alpha = 0.08f))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = stringResource(Res.string.carplay_link_log_placeholder),
                        style = COUITheme.textStyles.bodyXS.copy(fontFamily = FontFamily.Monospace),
                        color = COUITheme.colorScheme.labelTertiary,
                    )
                }
            }
        }
    }
}
