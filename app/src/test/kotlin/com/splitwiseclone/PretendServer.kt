package com.splitwiseclone

import android.app.Activity
import com.splitwiseclone.bridge.SharedRecord
import com.splitwiseclone.bridge.SharedRecordKind
import com.splitwiseclone.cloud.AccountStore
import com.splitwiseclone.cloud.CloudBatch
import com.splitwiseclone.cloud.CloudUser
import com.splitwiseclone.cloud.GroupCloud
import com.splitwiseclone.cloud.NotAllowedException
import com.splitwiseclone.cloud.PERSONAL
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException

/**
 * Follows the same rules as `firestore.rules`, in memory, like `web/test/pretend-cloud.ts`. The real
 * ones are tested from the website. Give each phone its own [connect]ion.
 */
class PretendServer {
    private data class Stored(val at: Long, val record: SharedRecord)
    private class SharedGroup(var invite: String?, val people: MutableMap<String, String?>) {
        /** Which account is which member. */
        val claims = mutableMapOf<String, String>()
    }

    /** By group code, or by account for what is theirs alone. */
    private val records = mutableMapOf<String, MutableMap<String, Stored>>()
    private val groups = mutableMapOf<String, SharedGroup>()
    private val invites = mutableMapOf<String, String>()
    private val memberships = mutableMapOf<String, MutableMap<String, String>>()
    private val changes = MutableStateFlow(0)
    private var clock = 0L

    fun connect(account: CloudUser, signedIn: Boolean = true) = Connection(account, signedIn)

    fun peopleIn(code: String): Set<String> = groups[code]?.people?.keys.orEmpty()

    /** Everything there is, as text. */
    fun contents(): String = records.entries.joinToString("\n") { (place, all) -> "$place: " + all.values.joinToString { it.record.body } }

    /** A group from before groups had people: only records, and a code that whoever had it could use. */
    fun addOld(account: String, code: String, member: String, contents: List<SharedRecord>) {
        records[code] = contents.associate { it.id to Stored(++clock, it) }.toMutableMap()
        memberships.getOrPut(account) { mutableMapOf() }[code] = member
    }

    /** [account] is who will be picked at the next sign-in. */
    inner class Connection(var account: CloudUser, signedIn: Boolean) : GroupCloud {
        val online = MutableStateFlow(true)
        override val user = MutableStateFlow(account.takeIf { signedIn })

        override suspend fun signIn(activity: Activity): Result<CloudUser?> = signIn()
        fun signIn(): Result<CloudUser?> = Result.success(account).also { user.value = account }
        override suspend fun signOut() {
            user.value = null
        }

        override suspend fun confirm(activity: Activity): Result<Boolean> = Result.success(true)
        override suspend fun deleteUser(): Result<Unit> = if (online.value) {
            Result.success(signOut())
        } else {
            Result.failure(IOException("offline"))
        }

        override fun storeOf(user: CloudUser): AccountStore = Store(user.id, this)
    }

    private inner class Store(private val account: String, private val connection: Connection) : AccountStore {
        private val mine get() = memberships.getOrPut(account) { mutableMapOf() }
        private fun isMember(code: String) = groups[code]?.people?.containsKey(account) == true
        private fun placeOf(code: String) = if (code == PERSONAL) "account $account" else code

        /** With a [code], only for people who are in that group. */
        private fun <T> request(code: String? = null, block: () -> T): Result<T> = when {
            !connection.online.value -> Result.failure(IOException("offline"))
            connection.user.value?.id != account -> Result.failure(NotAllowedException())
            code != null && code != PERSONAL && !isMember(code) -> Result.failure(NotAllowedException())
            else -> try {
                Result.success(block()).also { changes.value += 1 }
            } catch (e: NotAllowedException) {
                Result.failure(e)
            }
        }

        /** Opening a link lets someone look. Only those who have joined can change anything. */
        private fun <T> requestJoined(code: String, block: () -> T): Result<T> = request(code) {
            if (code != PERSONAL && groups.getValue(code).people[account] == null) throw NotAllowedException()
            block()
        }

        private fun isTaken(code: String, member: String): Boolean {
            val group = groups.getValue(code)
            val holder = group.claims[member]
            return holder != null && holder != account && group.people[holder] == member
        }

        /** Whoever has joined decides on their own details. All that others can say is that they are taken out. */
        private fun mayStore(code: String, next: SharedRecord, old: SharedRecord?): Boolean {
            if (code == PERSONAL || next.kind != SharedRecordKind.MEMBER) return true
            if (next.id == "member:${groups.getValue(code).people[account]}") return true
            fun SharedRecord.fields() = Json.parseToJsonElement(body).jsonObject
            fun SharedRecord.saysJoined() = fields()["joined"]?.jsonPrimitive?.booleanOrNull == true
            return if (old?.saysJoined() == true) old.fields() - "removed" == next.fields() - "removed" else !next.saysJoined()
        }

        private fun batch(code: String, after: Long): CloudBatch {
            val found = records[placeOf(code)].orEmpty().values.filter { it.at > after }
            return CloudBatch(found.map { it.record }, found.maxOfOrNull { it.at } ?: after)
        }

        override suspend fun push(code: String, records: List<SharedRecord>) = requestJoined(code) {
            val known = this@PretendServer.records.getOrPut(placeOf(code)) { mutableMapOf() }
            records.filter { it.version > (known[it.id]?.record?.version ?: -1L) }
                .onEach { if (!mayStore(code, it, known[it.id]?.record)) throw NotAllowedException() }
                .onEach { known[it.id] = Stored(++clock, it) }
        }

        override suspend fun fetch(code: String, cursorMs: Long) = request(code) { batch(code, cursorMs) }

        override fun changes(code: String, cursorMs: Long): Flow<CloudBatch> =
            combine(changes, connection.online) { _, isOnline ->
                if (!isOnline) throw IOException("offline")
                if (code != PERSONAL && !isMember(code)) throw NotAllowedException()
                batch(code, cursorMs)
            }.distinctUntilChanged()

        override fun groups(): Flow<Map<String, String>> =
            combine(changes, connection.online) { _, isOnline ->
                if (!isOnline) throw IOException("offline")
                mine.toMap()
            }.distinctUntilChanged()

        override suspend fun open(code: String, member: String, old: Boolean): Result<Unit> = request {
            val group = groups[code]
            when {
                group == null -> {
                    groups[code] = SharedGroup(code.takeIf { old }, mutableMapOf(account to member))
                    if (old) invites[code] = code
                }
                isTaken(code, member) -> throw NotAllowedException()
                isMember(code) || (old && invites[code] == code) -> group.people[account] = member
                else -> throw NotAllowedException()
            }
            mine[code] = member
        }

        override suspend fun claim(code: String, member: String): Result<Unit> = request(code) {
            if (!isTaken(code, member)) groups.getValue(code).claims[member] = account
        }

        override suspend fun isIn(code: String) = request { isMember(code) }

        override suspend fun leave(code: String): Result<Unit> = request { goOut(code) }

        override suspend fun erase(): Result<Unit> = request {
            mine.keys.toList().forEach { goOut(it) }
            records.remove(placeOf(PERSONAL))
        }

        /** The last one out takes the group along. */
        private fun goOut(code: String) {
            val group = groups[code]
            group?.people?.remove(account)
            if (group != null && group.people.values.all { it == null }) {
                group.invite?.let { invites.remove(it) }
                groups.remove(code)
                records.remove(code)
            }
            mine.remove(code)
        }

        override suspend fun shutOut(code: String, member: String): Result<Unit> = requestJoined(code) {
            val people = groups.getValue(code).people
            val theirs = people.filter { (who, role) -> role == member && who != account }.keys.toList()
            theirs.forEach { people.remove(it) }
            if (theirs.isNotEmpty()) replaceInvite(code, null)
        }

        override suspend fun invite(code: String) = request(code) { groups.getValue(code).invite }

        override suspend fun setInvite(code: String, invite: String?) = requestJoined(code) { replaceInvite(code, invite) }

        private fun replaceInvite(code: String, invite: String?) {
            val group = groups.getValue(code)
            group.invite?.let { invites.remove(it) }
            invite?.let { invites[it] = code }
            group.invite = invite
            group.people.entries.removeAll { it.value == null && it.key != account }
        }

        override suspend fun enter(invite: String) = request {
            invites[invite]?.also { code -> groups.getValue(code).people.putIfAbsent(account, null) }
        }
    }
}
