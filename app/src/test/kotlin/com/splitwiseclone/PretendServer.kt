package com.splitwiseclone

import android.app.Activity
import com.splitwiseclone.bridge.SharedRecord
import com.splitwiseclone.cloud.CloudBatch
import com.splitwiseclone.cloud.CloudUser
import com.splitwiseclone.cloud.GroupCloud
import com.splitwiseclone.cloud.RememberedGroup
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import java.io.IOException

/** Follows the same rules as `firestore.rules`, in memory. Give each phone its own [connect]ion. */
class PretendServer {
    private data class Stored(val at: Long, val record: SharedRecord)

    private val groups = MutableStateFlow<Map<String, Map<String, Stored>>>(emptyMap())
    private val memberships = mutableMapOf<String, MutableMap<String, String>>()
    private var clock = 0L

    fun connect(account: CloudUser, signedIn: Boolean = true) = Connection(account, signedIn)

    inner class Connection(private val account: CloudUser, signedIn: Boolean) : GroupCloud {
        val online = MutableStateFlow(true)
        override val user = MutableStateFlow(account.takeIf { signedIn })

        override suspend fun signIn(activity: Activity): Result<CloudUser?> = signIn()
        fun signIn(): Result<CloudUser?> = Result.success(account).also { user.value = account }
        override suspend fun signOut() {
            user.value = null
        }

        private fun <T> request(block: () -> T): Result<T> = when {
            !online.value -> Result.failure(IOException("offline"))
            user.value == null -> Result.failure(IOException("signed out"))
            else -> Result.success(block())
        }

        override suspend fun push(code: String, records: List<SharedRecord>): Result<List<SharedRecord>> = request {
            val current = groups.value[code].orEmpty()
            records.filter { it.version > (current[it.id]?.record?.version ?: -1L) }.also { newer ->
                groups.update { all -> all + (code to (current + newer.associate { it.id to Stored(++clock, it) })) }
            }
        }

        override suspend fun fetch(code: String): Result<CloudBatch> = request { batch(code, 0L) }

        override fun changes(code: String, cursorMs: Long): Flow<CloudBatch> =
            combine(groups, online) { _, isOnline ->
                if (!isOnline) throw IOException("offline")
                batch(code, cursorMs)
            }.distinctUntilChanged()

        private fun batch(code: String, after: Long): CloudBatch {
            val stored = groups.value[code].orEmpty().values.filter { it.at > after }
            return CloudBatch(stored.map { it.record }, stored.maxOfOrNull { it.at } ?: after)
        }

        override suspend fun remember(group: RememberedGroup): Result<Unit> = request {
            memberships.getOrPut(account.id) { mutableMapOf() }[group.code] = group.memberId
        }

        override suspend fun forget(code: String): Result<Unit> = request { memberships[account.id]?.remove(code) }
            .map { }

        override suspend fun remembered(): Result<List<RememberedGroup>> = request {
            memberships[account.id].orEmpty().map { RememberedGroup(it.key, it.value) }
        }
    }
}
