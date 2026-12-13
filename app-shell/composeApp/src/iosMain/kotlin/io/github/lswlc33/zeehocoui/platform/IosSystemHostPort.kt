package io.github.lswlc33.zeehocoui.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.lswlc33.zeehocoui.data.AppRepository
import platform.Foundation.NSUserDefaults

/**
 * iOS SystemHostPort backed by AppRepository and NSUserDefaults.
 * Provides account-scoped message inbox access, persistent local read state,
 * and persistent multi-account vehicle aggregation toggle.
 */
public class IosSystemHostPort(repository: AppRepository) : RepositorySystemHostPort(repository) {
    private val defaults = NSUserDefaults.standardUserDefaults
    private var persistedAggregate by mutableStateOf(defaults.boolForKey(KEY_AGGREGATE_VEHICLES))
    private val persistedReads = mutableStateMapOf<String, Set<String>>()

    @Composable
    override fun aggregateVehicles(): Boolean = persistedAggregate

    override suspend fun saveAggregateVehicles(identity: SystemHostIdentity, aggregate: Boolean): Boolean {
        if (repository?.state?.value?.let(identity::matches) != true) return false
        persistedAggregate = aggregate
        defaults.setBool(aggregate, forKey = KEY_AGGREGATE_VEHICLES)
        defaults.synchronize()
        return true
    }

    @Composable
    override fun messageReadIds(identity: SystemHostIdentity): Set<String> {
        val accountId = identity.accountId
        if (accountId.isBlank()) return emptySet()
        return persistedReads.getOrPut(accountId) { loadReadIds(accountId) }
    }

    override fun markMessagesRead(identity: SystemHostIdentity, ids: Set<String>) {
        if (repository?.state?.value?.let(identity::matches) != true || identity.accountId.isBlank()) return
        val accountId = identity.accountId
        val existing = persistedReads[accountId] ?: loadReadIds(accountId)
        val merged = (existing + ids.filter { it.isNotBlank() && it.length <= 256 })
            .toList()
            .takeLast(1024)
            .toSet()
        persistedReads[accountId] = merged
        saveReadIds(accountId, merged)
    }

    private fun readKey(accountId: String): String = "$KEY_MSG_READ_PREFIX$accountId"

    private fun loadReadIds(accountId: String): Set<String> {
        val raw = defaults.stringForKey(readKey(accountId)).orEmpty()
        if (raw.isBlank()) return emptySet()
        return raw.split('\n').filter { it.isNotBlank() && it.length <= 256 }.toSet()
    }

    private fun saveReadIds(accountId: String, ids: Set<String>) {
        defaults.setObject(ids.joinToString("\n"), forKey = readKey(accountId))
        defaults.synchronize()
    }

    private companion object {
        private const val KEY_AGGREGATE_VEHICLES = "zeehocoui.system.aggregate_vehicles.v1"
        private const val KEY_MSG_READ_PREFIX = "zeehocoui.system.msg_read.v1."
    }
}
