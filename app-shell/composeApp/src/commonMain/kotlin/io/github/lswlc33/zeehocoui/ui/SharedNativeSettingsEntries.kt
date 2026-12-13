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
 * iOS 的小组件/实时活动只在「车辆设置」底部与系统设置中进入，CarPlay 由「车机互联」承载。
 * APP 设置面板不再重复这两个入口，因此该槽位保持为空。
 */
@Composable
internal fun SharedNativeSettingsEntries(
    widgetsAvailable: Boolean,
    carPlayAvailable: Boolean,
    onOpen: (String) -> Unit,
) = Unit
