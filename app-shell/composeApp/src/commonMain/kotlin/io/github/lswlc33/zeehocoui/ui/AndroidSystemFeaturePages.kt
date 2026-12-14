package io.github.lswlc33.zeehocoui.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.*
import io.github.lswlc33.zeehocoui.platform.SystemHostIdentity
import kotlinx.serialization.json.*
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.lswlc33.zeehocoui.data.AppState
import io.github.lswlc33.zeehocoui.data.AppRepository
import io.github.lswlc33.zeehocoui.data.AppFeatureIdentity
import io.github.lswlc33.zeehocoui.data.AppFeatureWriteTicket
import io.github.lswlc33.zeehocoui.platform.LocalSystemHostPort
import io.github.lswlc33.zeehocoui.platform.LocalMediaHostPort
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.decodeToImageBitmap
import kotlinx.coroutines.*
import org.jetbrains.compose.resources.getString
import io.github.lswlc33.zeehocoui.resources.*
import io.github.suqi8.coui.kmp.basic.*
import io.github.suqi8.coui.kmp.basic.ChipTabRow
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.basic.Check
import io.github.suqi8.coui.kmp.icon.extended.ChevronForward
import io.github.suqi8.coui.kmp.icon.extended.Delete
import io.github.suqi8.coui.kmp.icon.extended.Email
import io.github.suqi8.coui.kmp.icon.extended.Refresh
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.squircle.squircleSurface
import io.github.suqi8.coui.kmp.theme.COUIRoundCorner
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.theme.LocalContentColor
import org.jetbrains.compose.resources.stringResource

public val androidSystemFeatureRoutes: Set<String> = setOf("messages", "services")

/** 官方 MessageListReq 的 messageKind：车辆默认第一项；私聊没有本地融云 SDK。 */
private enum class AndroidMessageChannel(val kind: Int?) {
    VEHICLE(3), SYSTEM(1), INTERACT(2), DEAL(4), CHAT(null),
}
private val androidMessageChannels = AndroidMessageChannel.entries.toList()

private fun androidMessageChannelLabel(channel: AndroidMessageChannel): org.jetbrains.compose.resources.StringResource = when (channel) {
    AndroidMessageChannel.VEHICLE -> Res.string.asp_cmi_channel_vehicle
    AndroidMessageChannel.SYSTEM -> Res.string.asp_cmi_channel_system
    AndroidMessageChannel.INTERACT -> Res.string.asp_cmi_channel_interact
    AndroidMessageChannel.DEAL -> Res.string.asp_cmi_channel_deal
    AndroidMessageChannel.CHAT -> Res.string.asp_cmi_channel_chat
}

/** The same message and service tree reads through the captured shared repository identity. */
@Composable
public fun AndroidSystemFeaturePage(
    id: String,
    state: AppState,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    require(id in androidSystemFeatureRoutes) { "Unsupported Android system feature: $id" }
    key(state.currentAccountId, state.accountEpoch, state.selectedVin, state.vehicleEpoch) {
        when (id) {
            "messages" -> AndroidSystemMessagesPage(state, onBack, modifier)
            "services" -> AndroidSystemServicesPage(state, onBack, modifier)
        }
    }
}

@Composable
private fun AndroidSystemMessagesPage(state: AppState, onBack: () -> Unit, modifier: Modifier) {
    CouiPage(title = stringResource(Res.string.asp_cmi_title), onBack = onBack, modifier = modifier,
        overlays = { AndroidSystemMessagesSheet(state, show = true, onDismiss = onBack) }) {}
}

/** The top-bar inbox stays over its originating page. Local reads never mark unseen server rows. */
@Composable
internal fun AndroidSystemMessagesSheet(
    state: AppState,
    show: Boolean,
    onDismiss: () -> Unit,
    onUnreadTotal: (Int?) -> Unit = {},
) {
    key(state.currentAccountId, state.accountEpoch, state.selectedVin, state.vehicleEpoch) {
        AndroidSystemMessageInbox(state, show, onDismiss, onUnreadTotal)
    }
}

internal fun systemMessagePageTerminal(data: JsonObject, rawCount: Int, page: Int, pageSize: Int): Boolean {
    fun number(vararg keys: String): Long? = keys.firstNotNullOfOrNull { (data[it] as? JsonPrimitive)?.longOrNull?.takeIf { n -> n >= 0 } }
    val pages = number("totalPages", "pages", "pageCount")
    val total = number("total", "totalCount", "totalElements")
    val observedEnd = (page.toLong() - 1) * pageSize + rawCount
    return rawCount < pageSize || (data["hasNext"] as? JsonPrimitive)?.booleanOrNull == false ||
        (data["hasMore"] as? JsonPrimitive)?.booleanOrNull == false ||
        pages != null && pages > 0 && page.toLong() == pages ||
        total != null && total >= observedEnd && total <= page.toLong() * pageSize
}

internal fun systemMessageUnread(server: Int?, rows: List<AndroidSystemMessage>, read: Set<String>, complete: Boolean): Int? {
    if (server == null) return null
    val remaining = (server - rows.filter { it.unread && it.id in read }.map { it.id }.distinct().size).coerceAtLeast(0)
    val observed = rows.mapTo(hashSetOf()) { it.id }
    return remaining.takeIf { it == 0 || read.isEmpty() || complete || read.all { id -> id in observed } }
}

private enum class SystemMessageMutationOutcome { VERIFIED, FAILED, UNCONFIRMED }
private data class SystemMessageMutationReadback(
    val outcome: SystemMessageMutationOutcome,
    val rows: List<AndroidSystemMessage> = emptyList(),
    val unread: Int? = null,
    val pagesComplete: Boolean = false,
)

/** Every server mutation is one-use/identity-bound, followed by list and unread readback. */
private suspend fun mutateSystemMessages(
    repository: AppRepository,
    identity: AppFeatureIdentity,
    kind: Int,
    endpoint: String,
    messageId: String?,
    pageCount: Int,
    template: AppState,
    isCurrent: () -> Boolean,
): SystemMessageMutationReadback {
    if (!isCurrent() || kind !in 1..4 || messageId?.let { it.isBlank() || it.length > 256 || it.any { c -> c.code < 32 || c.code == 127 } } == true)
        return SystemMessageMutationReadback(SystemMessageMutationOutcome.FAILED)
    var ticket: AppFeatureWriteTicket? = null
    try {
        val query = buildMap {
            put("messageKind", kind.toString())
            if (messageId != null) put("messageId", messageId)
        }
        ticket = repository.prepareFeatureWrite(identity, endpoint, query)
        if (!isCurrent()) {
            repository.cancelFeatureWrite(ticket.id)
            ticket = null
            return SystemMessageMutationReadback(SystemMessageMutationOutcome.UNCONFIRMED)
        }
        val sent = repository.confirmFeatureWrite(ticket.id)
        ticket = null
        if (!isCurrent()) return SystemMessageMutationReadback(SystemMessageMutationOutcome.UNCONFIRMED)
        if (!sent.ok) return SystemMessageMutationReadback(SystemMessageMutationOutcome.FAILED)

        val rows = linkedMapOf<String, AndroidSystemMessage>()
        var complete = false
        val maxPage = pageCount.coerceIn(1, 50)
        for (page in 1..maxPage) {
            if (!isCurrent()) return SystemMessageMutationReadback(SystemMessageMutationOutcome.UNCONFIRMED)
            val listReply = repository.callFeature(identity, "msg_list", mapOf(
                "messageKind" to kind.toString(), "page" to page.toString(), "pageSize" to "20",
            ))
            if (!isCurrent() || !listReply.ok) return SystemMessageMutationReadback(SystemMessageMutationOutcome.UNCONFIRMED)
            val data = listReply.obj()
            val raw = data["messageVOList"] as? JsonArray ?: data["list"] as? JsonArray
                ?: return SystemMessageMutationReadback(SystemMessageMutationOutcome.UNCONFIRMED)
            val mapped = androidSystemMessages(template.copy(responses = mapOf("msg_list" to listReply)))
            if (!mapped.loaded) return SystemMessageMutationReadback(SystemMessageMutationOutcome.UNCONFIRMED)
            mapped.rows.forEach { row -> rows[row.id.ifBlank { row.title + "\n" + row.time + "\n" + row.body }] = row }
            complete = systemMessagePageTerminal(data, raw.size, page, 20)
            if (complete) break
        }
        val unreadReply = repository.callFeature(identity, "msg_unread", mapOf("messageKind" to kind.toString()))
        if (!isCurrent() || !unreadReply.ok) return SystemMessageMutationReadback(
            SystemMessageMutationOutcome.UNCONFIRMED, rows.values.toList(), pagesComplete = complete,
        )
        val unread = (unreadReply.obj()["noRead"] as? JsonPrimitive)?.intOrNull?.takeIf { it >= 0 }
            ?: return SystemMessageMutationReadback(SystemMessageMutationOutcome.UNCONFIRMED, rows.values.toList(), pagesComplete = complete)
        val currentRows = rows.values.toList()
        val verified = when (endpoint) {
            "msg_read_one" -> currentRows.firstOrNull { it.id == messageId }?.unread == false
            "msg_del_one" -> currentRows.none { it.id == messageId }
            "msg_read_all" -> unread == 0
            "msg_del_all" -> unread == 0 && currentRows.isEmpty()
            else -> false
        }
        return SystemMessageMutationReadback(
            if (verified) SystemMessageMutationOutcome.VERIFIED else SystemMessageMutationOutcome.UNCONFIRMED,
            currentRows, unread, complete,
        )
    } catch (cancelled: CancellationException) {
        ticket?.let { repository.cancelFeatureWrite(it.id) }
        throw cancelled
    } catch (_: Exception) {
        ticket?.let { repository.cancelFeatureWrite(it.id) }
        return SystemMessageMutationReadback(SystemMessageMutationOutcome.UNCONFIRMED)
    }
}

@Composable
private fun AndroidSystemMessageInbox(
    state: AppState,
    show: Boolean,
    onDismiss: () -> Unit,
    onUnreadTotal: (Int?) -> Unit,
) {
    val host = LocalSystemHostPort.current
    val repository = host.repository
    val scope = rememberCoroutineScope()
    val systemIdentity = remember(state.accountEpoch, state.vehicleEpoch) { SystemHostIdentity.capture(state) }
    val identity = remember(repository, systemIdentity) { repository?.captureFeatureIdentity() }
    val active = rememberUpdatedState(show)
    val storedReads = host.messageReadIds(systemIdentity)
    var localReads by remember { mutableStateOf(emptySet<String>()) }
    var rows by remember { mutableStateOf(emptyList<AndroidSystemMessage>()) }
    var serverUnread by remember { mutableStateOf<Int?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var hasMore by remember { mutableStateOf(true) }
    var nextPage by remember { mutableIntStateOf(1) }
    var fingerprints by remember { mutableStateOf(emptySet<String>()) }
    var issue by remember { mutableStateOf<org.jetbrains.compose.resources.StringResource?>(null) }
    var busy by remember { mutableStateOf(false) }
    var generation by remember { mutableIntStateOf(0) }
    var readJob by remember { mutableStateOf<Job?>(null) }
    var confirmReadAll by remember { mutableStateOf(false) }
    var confirmClearAll by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<AndroidSystemMessage?>(null) }
    var detail by remember { mutableStateOf<AndroidSystemMessage?>(null) }
    var messageFeedback by remember { mutableStateOf<org.jetbrains.compose.resources.StringResource?>(null) }
    var channel by remember(identity) { mutableStateOf(AndroidMessageChannel.VEHICLE) }
    val listState = rememberLazyListState()
    fun current(): Boolean = active.value && identity != null && repository?.featureIdentityCurrent(identity) == true
    fun mark(ids: Set<String>) {
        if (!current()) return
        val accepted = ids.filter { it.isNotBlank() && it.length <= 256 }.toSet()
        localReads = localReads + accepted
        host.markMessagesRead(systemIdentity, accepted)
    }
    fun close() {
        // Opening/closing the inbox is not a server read receipt. Only mark locally after a verified server read.
        readJob?.cancel()
        detail = null
        deleteTarget = null
        confirmReadAll = false
        confirmClearAll = false
        onDismiss()
    }
    fun load(reset: Boolean) {
        val repo = repository ?: return
        val captured = identity ?: return
        val kind = channel.kind ?: return
        if (!current() || busy && !reset || !hasMore && !reset || state.account == null) return
        if (reset) { readJob?.cancel(); generation++ }
        val run = generation
        val page = if (reset) 1 else nextPage
        busy = true; issue = null
        readJob = scope.launch {
            try {
                val channelParams = mapOf("messageKind" to kind.toString())
                val unread = if (reset) async { repo.callFeature(captured, "msg_unread", channelParams) } else null
                val reply = repo.callFeature(captured, "msg_list", channelParams + mapOf("page" to page.toString(), "pageSize" to "20"))
                check(reply.ok)
                val data = reply.obj()
                val raw = data["messageVOList"] as? JsonArray ?: data["list"] as? JsonArray ?: error("MESSAGE_PAGE_INVALID")
                val parsed = androidSystemMessages(state.copy(responses = mapOf("msg_list" to reply)))
                val count = unread?.await()?.takeIf { it.ok }?.obj()?.get("noRead") as? JsonPrimitive
                ensureActive()
                if (!current() || generation != run) return@launch
                val merged = linkedMapOf<String, AndroidSystemMessage>()
                fun key(row: AndroidSystemMessage): String = row.id.takeIf(String::isNotBlank)?.let { "id:" + it }
                    ?: row.title + "\n" + row.time + "\n" + row.body
                if (!reset) rows.forEach { merged[key(it)] = it }
                val before = merged.size
                parsed.rows.forEach { merged[key(it)] = it }
                val fingerprint = raw.toString()
                val repeated = page > 1 && (fingerprint in fingerprints || merged.size == before && raw.isNotEmpty())
                rows = merged.values.toList()
                fingerprints = (if (reset) emptySet() else fingerprints) + fingerprint
                nextPage = page + 1; loaded = true
                hasMore = !repeated && !systemMessagePageTerminal(data, raw.size, page, 20)
                if (reset) serverUnread = count?.intOrNull?.takeIf { it >= 0 } ?: parsed.unreadCount
                if (repeated) issue = Res.string.sys_panel_message_repeated
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { if (current() && generation == run) issue = Res.string.sys_panel_message_failed }
            finally { if (generation == run) busy = false }
        }
    }
    fun mutate(endpoint: String, messageId: String? = null) {
        val repo = repository ?: return
        val captured = identity ?: return
        val kind = channel.kind ?: return
        if (!current() || busy) return
        val targetIndex = messageId?.let { id -> rows.indexOfFirst { it.id == id } } ?: -1
        val pagesToRead = if (targetIndex >= 0) (targetIndex / 20 + 1).coerceAtLeast(1) else nextPage.coerceAtLeast(1)
        busy = true
        messageFeedback = null
        scope.launch {
            try {
                val result = mutateSystemMessages(repo, captured, kind, endpoint, messageId, pagesToRead, state) { current() }
                if (!current()) return@launch
                if (result.rows.isNotEmpty() || result.pagesComplete) {
                    rows = result.rows
                    loaded = true
                    hasMore = !result.pagesComplete
                    nextPage = ((rows.size + 19) / 20 + 1).coerceAtLeast(2)
                    fingerprints = emptySet()
                }
                result.unread?.let { serverUnread = it }
                when (result.outcome) {
                    SystemMessageMutationOutcome.VERIFIED -> {
                        issue = null
                        messageFeedback = when (endpoint) {
                            "msg_read_one", "msg_read_all" -> Res.string.asp_cmi_mutation_read_ok
                            else -> Res.string.asp_cmi_mutation_delete_ok
                        }
                        if (endpoint == "msg_read_one" && messageId != null) mark(setOf(messageId))
                        if (endpoint == "msg_read_all") mark(rows.mapNotNull { it.id.takeIf(String::isNotBlank) }.toSet())
                        if (endpoint == "msg_del_one") { detail = null; deleteTarget = null }
                        if (endpoint == "msg_del_all") { detail = null; deleteTarget = null }
                        val total = repo.callFeature(captured, "msg_all_unread")
                        if (current()) onUnreadTotal(androidSystemAllUnread(total))
                    }
                    SystemMessageMutationOutcome.FAILED -> messageFeedback = Res.string.asp_cmi_mutation_failed
                    SystemMessageMutationOutcome.UNCONFIRMED -> messageFeedback = Res.string.asp_cmi_mutation_unconfirmed
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { if (current()) messageFeedback = Res.string.asp_cmi_mutation_unconfirmed }
            finally { if (current()) busy = false }
        }
    }
    LaunchedEffect(show, identity, channel) {
        if (show) {
            readJob?.cancel(); generation++
            detail = null; issue = null; messageFeedback = null; localReads = emptySet(); loaded = false; hasMore = true
            nextPage = 1; fingerprints = emptySet(); rows = emptyList(); serverUnread = null
            val repo = repository
            val captured = identity
            if (repo != null && captured != null) scope.launch {
                val total = repo.callFeature(captured, "msg_all_unread")
                if (current()) onUnreadTotal(androidSystemAllUnread(total))
            }
            if (channel != AndroidMessageChannel.CHAT) load(true)
        } else { readJob?.cancel(); detail = null; deleteTarget = null; confirmReadAll = false; confirmClearAll = false }
    }
    LaunchedEffect(show, identity, listState, channel) {
        if (show && channel != AndroidMessageChannel.CHAT) snapshotFlow {
            val layout = listState.layoutInfo
            // Wait for newly appended rows to be measured before accepting another bottom event.
            val expectedItems = rows.size.coerceAtLeast(1) + 2 // section, rows or empty state, footer
            loaded && hasMore && !busy && issue == null && layout.totalItemsCount == expectedItems &&
                layout.visibleItemsInfo.lastOrNull()?.key == "messages_footer" && !listState.canScrollForward
        }.collect { bottom -> if (bottom) load(false) }
    }
    DisposableEffect(repository, identity) {
        onDispose { readJob?.cancel() }
    }
    val read = storedReads + localReads
    val unread = systemMessageUnread(serverUnread, rows, read, loaded && !hasMore && issue == null)
    val cardColors = CardDefaults.defaultColors()
    val isChat = channel == AndroidMessageChannel.CHAT
    CouiBottomSheet(show = show, title = stringResource(Res.string.asp_cmi_title), heightFraction = 0.82f,
        subtitle = when {
            isChat -> stringResource(Res.string.asp_cmi_chat_unavailable)
            unread != null -> stringResource(Res.string.asp_cmi_channel_unread_total, stringResource(androidMessageChannelLabel(channel)), unread)
            else -> stringResource(Res.string.asp_message_unread_unknown)
        },
        scrollContent = false, onDismiss = { if (detail != null) detail = null else close() },
        startAction = if (isChat) null else {{
            IconButton(enabled = !busy && current() && state.account != null, onClick = { confirmReadAll = true }) {
                Icon(COUIIcons.Basic.Check, stringResource(Res.string.asp_cms_read_all), Modifier.size(24.dp))
            }
        }},
        endAction = if (isChat) null else {{
            IconButton(enabled = !busy && current(), onClick = { load(true) }) {
                if (busy) CircularProgressIndicator(size = 24.dp)
                else Icon(COUIIcons.Refresh, stringResource(Res.string.asp_cms_refresh), Modifier.size(24.dp))
            }
        }},
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight()) {
            ChipTabRow(
                tabs = androidMessageChannels.map { stringResource(androidMessageChannelLabel(it)) },
                selectedTabIndex = androidMessageChannels.indexOf(channel).coerceAtLeast(0),
                onTabSelected = { index -> if (!busy) androidMessageChannels.getOrNull(index)?.let { channel = it } },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 10.dp),
            )
            messageFeedback?.let { feedback ->
                Text(stringResource(feedback), style = COUITheme.textStyles.bodyS,
                    color = COUITheme.colorScheme.labelSecondary, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp))
            }
            if (isChat) {
                Column(Modifier.fillMaxWidth().weight(1f).padding(20.dp)) {
                    Text(stringResource(Res.string.asp_cmi_channel_chat), style = COUITheme.textStyles.headlineS,
                        color = COUITheme.colorScheme.labelPrimary)
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(Res.string.asp_cmi_chat_body), style = COUITheme.textStyles.bodyM,
                        color = COUITheme.colorScheme.labelSecondary)
                }
            } else LazyColumn(state = listState, modifier = Modifier.fillMaxWidth().weight(1f)) {
            item(key = "messages_header", contentType = "messages_header") {
                PreferenceCategory(title = stringResource(androidMessageChannelLabel(channel)))
            }
            if (rows.isEmpty()) item(key = "messages_empty", contentType = "messages_empty") {
                Text(stringResource(if (loaded) Res.string.asp_home_msg_empty else Res.string.asp_home_msg_not_loaded),
                    style = COUITheme.textStyles.bodyM, color = COUITheme.colorScheme.labelSecondary, modifier = Modifier.padding(16.dp))
            }
            itemsIndexed(rows, key = { _, message ->
                if (message.id.isNotBlank()) "message:id:" + message.id
                else "message:content:" + message.title + "\n" + message.time + "\n" + message.body
            }, contentType = { _, _ -> "message" }) { index, message ->
                val top = if (index == 0) CardDefaults.CornerRadius else 0.dp
                val bottom = if (index == rows.lastIndex) CardDefaults.CornerRadius else 0.dp
                CompositionLocalProvider(LocalCardListPosition provides cardListPositionOf(index, rows.size),
                    LocalContentColor provides cardColors.contentColor) {
                    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                        .semantics(mergeDescendants = false) { isTraversalGroup = true }
                        .squircleSurface(color = cardColors.color, topStart = top, topEnd = top,
                            bottomEnd = bottom, bottomStart = bottom, weight = COUIRoundCorner.Normal.Weight)) {
                        val pendingRead = message.unread && message.id !in read
                        BasicComponent(title = message.title.ifBlank { stringResource(Res.string.asp_home_msg_untitled) },
                            summary = listOf(stringResource(if (pendingRead) Res.string.asp_home_msg_unread_row else Res.string.asp_home_msg_read_row), message.time).filter(String::isNotBlank).joinToString(" · "),
                            startAction = { Icon(COUIIcons.Email, null, Modifier.size(24.dp), tint = if (pendingRead) COUITheme.colorScheme.primary else COUITheme.colorScheme.labelTertiary) },
                            startBadge = pendingRead, endIcon = { Icon(COUIIcons.ChevronForward, null, Modifier.size(18.dp), tint = COUITheme.colorScheme.labelTertiary) },
                            onClick = {
                                val repo = repository
                                val captured = identity
                                val id = message.id
                                if (repo != null && captured != null && id.isNotBlank() && current() && !busy) {
                                    detail = message
                                    busy = true
                                    scope.launch {
                                        val result = mutateSystemMessages(repo, captured, channel.kind ?: 3, "msg_read_one", id, nextPage, state) { current() }
                                        if (current()) {
                                            mark(setOf(id))
                                            rows = result.rows.ifEmpty { rows }
                                            serverUnread = result.unread ?: serverUnread
                                            if (result.outcome == SystemMessageMutationOutcome.FAILED) issue = Res.string.asp_cmi_mutation_failed
                                            if (result.outcome == SystemMessageMutationOutcome.UNCONFIRMED) issue = Res.string.asp_cmi_mutation_unconfirmed
                                        }
                                        busy = false
                                    }
                                }
                            })
                    }
                }
            }
            if (rows.isNotEmpty()) item(key = "messages_clear", contentType = "messages_clear") {
                BasicComponent(
                    title = stringResource(Res.string.asp_cmi_clear_all),
                    onClick = if (!busy && current()) ({ confirmClearAll = true }) else null,
                    endIcon = { Icon(COUIIcons.Delete, null, Modifier.size(20.dp), tint = COUITheme.colorScheme.error) },
                )
            }
            item(key = "messages_footer", contentType = "messages_footer") {
                Column(Modifier.fillMaxWidth().padding(top = if (rows.isEmpty()) 0.dp else 16.dp)) {
                    val error = issue
                    when {
                        error != null -> BasicComponent(title = stringResource(error), summary = stringResource(Res.string.sys_panel_message_retry), onClick = { load(true) })
                        loaded && !hasMore -> Text(stringResource(Res.string.sys_panel_message_end), style = COUITheme.textStyles.bodyS,
                            color = COUITheme.colorScheme.labelSecondary, modifier = Modifier.padding(16.dp))
                        else -> Spacer(Modifier.height(1.dp))
                    }
                }
            }
        }
    }
    }
    CouiOverlayDialog(show = show && confirmReadAll, title = stringResource(Res.string.asp_cmi_read_all_confirm, stringResource(androidMessageChannelLabel(channel))),
        summary = stringResource(Res.string.asp_cmi_read_all_confirm, stringResource(androidMessageChannelLabel(channel))),
        onDismissRequest = { confirmReadAll = false }) {
        DialogButtonBar(
            negative = DialogButtonBarAction(stringResource(Res.string.asp_cs_cancel)) { confirmReadAll = false },
            positive = DialogButtonBarAction(stringResource(Res.string.asp_cs_confirm), recommended = true, enabled = !busy && current()) {
                confirmReadAll = false
                mutate("msg_read_all")
            },
        )
    }
    CouiOverlayDialog(show = show && confirmClearAll, title = stringResource(Res.string.asp_cmi_clear_all),
        summary = stringResource(Res.string.asp_cmi_clear_all_confirm), onDismissRequest = { confirmClearAll = false }) {
        DialogButtonBar(
            negative = DialogButtonBarAction(stringResource(Res.string.asp_cs_cancel)) { confirmClearAll = false },
            positive = DialogButtonBarAction(stringResource(Res.string.asp_cs_confirm), recommended = true, enabled = !busy && current()) {
                confirmClearAll = false
                mutate("msg_del_all")
            },
        )
    }
    val message = detail
    CouiOverlayDialog(show = show && message != null, title = message?.title?.ifBlank { stringResource(Res.string.asp_home_msg_untitled) },
        summary = message?.body, onDismissRequest = { detail = null }, customContent = {
            if (show && state.mapVisible) message?.imageUrl?.let { AndroidSystemMessageImage(it, state.mapVisible) }
        }) {
        DialogButtonBar(
            negative = DialogButtonBarAction(stringResource(Res.string.asp_cmi_delete)) { deleteTarget = message },
            positive = DialogButtonBarAction(stringResource(Res.string.asp_cs_confirm), recommended = true) { detail = null },
        )
    }
    CouiOverlayDialog(show = show && deleteTarget != null, title = stringResource(Res.string.asp_cmi_delete),
        summary = stringResource(Res.string.asp_cmi_delete_confirm), onDismissRequest = { deleteTarget = null }) {
        DialogButtonBar(
            negative = DialogButtonBarAction(stringResource(Res.string.asp_cs_cancel)) { deleteTarget = null },
            positive = DialogButtonBarAction(stringResource(Res.string.asp_cs_confirm), recommended = true, enabled = !busy && current()) {
                val id = deleteTarget?.id
                deleteTarget = null
                if (!id.isNullOrBlank()) mutate("msg_del_one", id)
            },
        )
    }
}

@OptIn(ExperimentalResourceApi::class)
@Composable
private fun AndroidSystemMessageImage(url: String, visible: Boolean) {
    val media = LocalMediaHostPort.current
    val repository = LocalSystemHostPort.current.repository
    val identity = remember(repository, url) { repository?.captureFeatureIdentity() }
    val client = remember(media) { media.createResourceClient() }
    val visibility = rememberUpdatedState(visible)
    var bitmap by remember(url) { mutableStateOf<ImageBitmap?>(null) }
    DisposableEffect(client) { onDispose { client?.close() } }
    LaunchedEffect(url, visible, client) {
        bitmap = null
        if (!visible || client == null) return@LaunchedEffect
        try {
            val cloud = AndroidMediaPublicCloud(client) { visibility.value && (identity == null || repository?.featureIdentityCurrent(identity) == true) }
            val authorized = cloud.authorize(url) ?: return@LaunchedEffect
            val bytes = cloud.asset(authorized, 4 * 1024 * 1024)
            bitmap = withContext(Dispatchers.Default) { bytes.decodeToImageBitmap() }
            bytes.fill(0)
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { bitmap = null }
    }
    if (visible) bitmap?.let { image -> Image(image, contentDescription = null, modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp).padding(horizontal = 24.dp)) }
}

@Composable
private fun AndroidSystemServicesPage(state: AppState, onBack: () -> Unit, modifier: Modifier) {
    val service = androidSystemService(state)
    val unknown = stringResource(Res.string.asp_unknown)
    val loaded = state.account != null && state.responses["service_recharge"]?.ok == true
    val feedback = rememberAndroidSystemFeedback()
    val repository = LocalSystemHostPort.current.repository
    val scope = rememberCoroutineScope()
    val identity = remember(repository, state.accountEpoch, state.vehicleEpoch) { repository?.captureFeatureIdentity() }
    var busy by remember { mutableStateOf(false) }
    fun refresh() { if (!busy) scope.launch {
        if (repository == null || identity == null || state.vehicle == null) return@launch
        busy = true
        try { repository.callFeature(identity, "service_recharge") }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { feedback.snackbar.showSnackbar(getString(Res.string.sys_failed)) }
        finally { busy = false }
    } }
    LaunchedEffect(identity) { refresh() }
    CouiPage(title = stringResource(Res.string.asp_cf_services), onBack = onBack, modifier = modifier,
        snackbarHostState = feedback.snackbar, onRefresh = { refresh() }, actions = {
            IconButton(enabled = !busy, onClick = { refresh() }) { Icon(COUIIcons.Refresh, stringResource(Res.string.asp_cms_refresh), Modifier.size(24.dp)) }
        }) {
        item("services") {
            AndroidSystemCard {
                if (service == null) {
                    item { BasicComponent(summary = stringResource(if (loaded) Res.string.asp_sv_no_service else Res.string.asp_service_not_loaded)) }
                } else {
                    item { BasicComponent(title = stringResource(Res.string.asp_sv_vehicle), summary = service.vehicle.ifBlank { unknown }) }
                    item { BasicComponent(title = stringResource(Res.string.asp_sv_end_date), summary = service.endDate.ifBlank { unknown }) }
                    item { BasicComponent(title = stringResource(Res.string.asp_sv_days_left), summary = service.daysLeft.ifBlank { unknown }) }
                    item { BasicComponent(title = stringResource(Res.string.asp_sv_activate_date), summary = service.activateDate.ifBlank { unknown }) }
                    item { BasicComponent(title = stringResource(Res.string.asp_sv_raw_status), summary = service.rawStatus.ifBlank { unknown }) }
                    item { BasicComponent(summary = stringResource(Res.string.asp_sv_status_note)) }
                }
            }
        }
    }
}
