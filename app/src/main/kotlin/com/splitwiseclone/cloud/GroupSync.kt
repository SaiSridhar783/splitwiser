package com.splitwiseclone.cloud

import android.app.Activity
import com.splitwiseclone.bridge.Group
import com.splitwiseclone.bridge.JoinSharedGroupRequest
import com.splitwiseclone.bridge.SharedGroupInfo
import com.splitwiseclone.bridge.SharedGroupPreview
import com.splitwiseclone.bridge.SharedRecord
import com.splitwiseclone.bridge.SharedRecordKind
import com.splitwiseclone.bridge.SplitwiseEngine
import com.splitwiseclone.bridge.UpdateProfileRequest
import com.splitwiseclone.bridge.UseAccountRequest
import com.splitwiseclone.bridge.User
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

enum class SyncStatus { SAVING, SAVED, OFFLINE }

/** How far saving has got, everything taken together. */
fun Map<String, SyncStatus>.overall(): SyncStatus = when {
    SyncStatus.OFFLINE in values -> SyncStatus.OFFLINE
    isEmpty() || SyncStatus.SAVING in values -> SyncStatus.SAVING
    else -> SyncStatus.SAVED
}

/** New installs call the owner "You", which means nothing on anyone else's phone. */
internal fun User?.needsName(): Boolean = this == null || name.isBlank() || name.equals("You", ignoreCase = true)

/** A group found through a link, not joined yet. */
class FoundGroup(val code: String, val preview: SharedGroupPreview, internal val batch: CloudBatch)

/**
 * Keeps everything in the account that is signed in, and groups the same for everyone in them. The
 * engine decides what changed and how to merge; this carries records between it and [cloud]. Edits
 * made without a connection wait in the engine. The website does the same in `web/src/sync.ts`.
 */
class GroupSync(private val engine: SplitwiseEngine, private val cloud: GroupCloud?) {

    /** One account in use. Unless it [listens], every round also asks what is new. */
    private class Session(val user: CloudUser, val store: AccountStore, val listens: Boolean) {
        /** Everything on this phone belongs to the account. */
        var isAdopted = false

        /** The account's groups as the server last told us, or null when it has not yet. */
        @Volatile
        var known: Map<String, String>? = null

        /** Groups that stopped sending changes. That happens to people who are taken out. */
        val cut: MutableSet<String> = ConcurrentHashMap.newKeySet()

        /** Groups that cannot be opened here, so as not to try again and again. */
        val unusable: MutableSet<String> = ConcurrentHashMap.newKeySet()

        /** Groups where the server knows which member this account is. */
        val claimed: MutableSet<String> = ConcurrentHashMap.newKeySet()
    }

    /** False when the app was built without a server. */
    val available: Boolean = cloud != null

    /** The Google account in use, or null. */
    val user: StateFlow<CloudUser?> = cloud?.user ?: MutableStateFlow(null)

    private val _groups = MutableStateFlow<Map<String, SharedGroupInfo>>(emptyMap())

    /** Groups kept online, by group id. */
    val groups: StateFlow<Map<String, SharedGroupInfo>> = _groups.asStateFlow()

    private val _status = MutableStateFlow<Map<String, SyncStatus>>(emptyMap())
    val status: StateFlow<Map<String, SyncStatus>> = _status.asStateFlow()

    private val _arriving = MutableStateFlow(false)

    /** True from signing in until what the account has is on this phone. */
    val arriving: StateFlow<Boolean> = _arriving.asStateFlow()

    private val _incoming = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Fires after something changed that was not done on this phone. */
    val incoming: SharedFlow<Unit> = _incoming.asSharedFlow()

    private val _removedFrom = MutableSharedFlow<String>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** The name of a group somebody just took you out of. */
    val removedFrom: SharedFlow<String> = _removedFrom.asSharedFlow()

    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val rounds = Mutex()
    private val accountChanges = Mutex()

    /** Call after any edit; sends whatever changed. */
    fun notifyEdited() {
        wake.trySend(Unit)
    }

    private fun openSession(user: CloudUser? = this.user.value, listens: Boolean = false): Session? =
        user?.let { Session(it, cloud!!.storeOf(it), listens) }

    /** Changes the engine on behalf of an account, unless that has been signed out meanwhile. */
    private suspend fun <T> change(session: Session, work: suspend () -> Result<T>): Result<T> = accountChanges.withLock {
        if (user.value?.id == session.user.id) work() else Result.failure(IllegalStateException("Signed out."))
    }

    /** Listens and sends until cancelled. Run it while the app is on screen. */
    suspend fun run() {
        user.distinctUntilChangedBy { it?.id }.collectLatest { user ->
            _status.value = emptyMap()
            val session = openSession(user, listens = true)
            if (session != null) {
                follow(session)
            } else {
                _arriving.value = false
                refreshGroups()
            }
        }
    }

    private suspend fun follow(session: Session): Unit = coroutineScope {
        val listeners = mutableMapOf<String, Job>()
        fun <T> listen(to: String, changes: Flow<T>, use: suspend (T) -> Unit) {
            if (listeners[to]?.isActive == true) return
            listeners[to] = launch {
                changes.catch {
                    session.cut += to
                    delay(RETRY_MS)
                    notifyEdited()
                }.collect { use(it) }
            }
        }
        notifyEdited()
        for (signal in wake) {
            listen(GROUPS, session.store.groups()) {
                session.known = it
                notifyEdited()
            }
            val isComplete = round(session)
            val online = refreshGroups().filter { it.online }
            (listeners.keys - online.map { it.groupId }.toSet() - GROUPS).forEach { listeners.remove(it)?.cancel() }
            online.forEach { info ->
                listen(info.groupId, session.store.changes(info.code, info.cursorMs)) { merge(session, info.groupId, it) }
                // Nothing waits for this, and a later round tries again. Edits get their place in time when they
                // are first noticed, which has to happen without a connection as well.
                if (info.code != PERSONAL && session.claimed.add(info.code)) {
                    launch { session.store.claim(info.code, info.selfMemberId).onFailure { session.claimed -= info.code } }
                }
            }
            if (!isComplete) {
                launch {
                    delay(RETRY_MS)
                    notifyEdited()
                }
            }
        }
    }

    /** One exchange with the server. True once it has everything from this phone. */
    private suspend fun round(session: Session): Boolean = rounds.withLock {
        val groupsAreHere = session.known != null
        val isComplete = adopt(session) && exchangeAll(session)
        if (!isComplete || groupsAreHere) _arriving.value = false
        isComplete
    }

    private suspend fun adopt(session: Session): Boolean {
        if (session.isAdopted) return true
        val request = UseAccountRequest(session.user.id, session.user.name, session.user.email)
        change(session) { engine.useAccount(request) }.onSuccess { isNew ->
            session.isAdopted = true
            if (isNew) _incoming.tryEmit(Unit)
        }
        if (isFirstTime()) _arriving.value = true
        return session.isAdopted
    }

    private suspend fun isFirstTime() = refreshGroups().firstOrNull { it.code == PERSONAL }?.cursorMs == 0L

    private suspend fun exchangeAll(session: Session): Boolean {
        val hasLeft = leaveDeleted(session)
        val hasFollowed = followAccount(session)
        // What the account already has comes first, or a new phone would overwrite it with nothing.
        if (isFirstTime()) {
            merge(session, PERSONAL, session.store.fetch(PERSONAL).getOrElse { return false })
            if (isFirstTime()) return false
        }
        val shared = refreshGroups().map { it.groupId }.toSet()
        engine.listGroups(includeArchived = true).getOrDefault(emptyList()).map { it.group.id }.filter { it !in shared }
            .forEach { id -> change(session) { engine.shareGroup(id, null) } }
        val hasSent = refreshGroups().map { exchange(session, it) }.all { it }
        refreshGroups()
        return hasLeft && hasFollowed && hasSent
    }

    private suspend fun leaveDeleted(session: Session): Boolean =
        engine.listGroupsToLeave().getOrDefault(emptyList()).map { code ->
            session.store.leave(code).onSuccess {
                session.known = session.known?.minus(code)
                change(session) { engine.markGroupLeft(code) }
            }.isSuccess
        }.all { it }

    /** Another device may have added or deleted groups. */
    private suspend fun followAccount(session: Session): Boolean {
        val known = session.known ?: return true
        val here = refreshGroups()
        here.filter { it.code != PERSONAL && it.online && it.code !in known }.forEach { info ->
            change(session) { engine.dropSharedGroup(info.groupId) }.onSuccess { _incoming.tryEmit(Unit) }
        }
        return (known - here.map { it.code }.toSet() - session.unusable)
            .map { (code, member) -> bringBack(session, code, member) }.all { it }
    }

    private suspend fun bringBack(session: Session, code: String, member: String): Boolean {
        val store = session.store
        var batch = store.fetch(code)
        if (batch.exceptionOrNull() is NotAllowedException) {
            val opened = store.open(code, member, old = true)
            batch = if (opened.isSuccess) store.fetch(code) else Result.failure(opened.exceptionOrNull()!!)
        }
        val (records, cursorMs) = batch.getOrElse { problem ->
            return problem is NotAllowedException && store.leave(code).isSuccess
        }
        change(session) {
            engine.joinSharedGroup(JoinSharedGroupRequest(code, records, memberId = member, cursorMs = cursorMs))
                .onSuccess { engine.markGroupOnline(it.id) }
        }.fold(onSuccess = { _incoming.tryEmit(Unit) }, onFailure = { session.unusable += code })
        return true
    }

    private suspend fun merge(session: Session, groupId: String, batch: CloudBatch) {
        if (batch.records.isEmpty() && groupId != PERSONAL) return
        change(session) { engine.applySharedRecords(groupId, batch.records, batch.cursorMs) }.onSuccess { hasChanged ->
            refreshGroups()
            if (hasChanged) _incoming.tryEmit(Unit)
        }
    }

    /** True once the server has everything of this group from this phone. */
    private suspend fun exchange(session: Session, info: SharedGroupInfo): Boolean {
        val problem = send(session, info).exceptionOrNull()
        if (problem == null) {
            setStatus(info.groupId, SyncStatus.SAVED)
            return true
        }
        val isOut = problem is NotAllowedException && info.code != PERSONAL && session.store.isIn(info.code).getOrNull() == false
        if (!isOut) {
            setStatus(info.groupId, SyncStatus.OFFLINE)
            return false
        }
        val name = engine.getGroupDetail(info.groupId).getOrNull()?.group?.name
        change(session) { engine.dropSharedGroup(info.groupId) }.onSuccess {
            _incoming.tryEmit(Unit)
            name?.let { _removedFrom.tryEmit(it) }
        }
        session.store.leave(info.code)
        return true
    }

    private suspend fun send(session: Session, info: SharedGroupInfo): Result<Unit> {
        val store = session.store
        if (!info.online) {
            store.open(info.code, info.selfMemberId, old = info.cursorMs > 0L).onFailure { return Result.failure(it) }
            change(session) { engine.markGroupOnline(info.groupId) }
            session.known = session.known?.plus(info.code to info.selfMemberId)
        }
        if (info.groupId in session.cut) {
            val isIn = info.code == PERSONAL || store.isIn(info.code).getOrElse { return Result.failure(it) }
            if (!isIn) return Result.failure(NotAllowedException())
            session.cut -= info.groupId
        }
        if (!session.listens) {
            merge(session, info.groupId, store.fetch(info.code, info.cursorMs).getOrElse { return Result.failure(it) })
        }
        // Nothing to send for a group that was deleted a moment ago.
        val changes = change(session) { engine.sharedChanges(info.groupId) }.getOrElse { return Result.success(Unit) }
        if (changes.isEmpty()) return Result.success(Unit)
        setStatus(info.groupId, SyncStatus.SAVING)
        changes.filter { it.isRemovedMember() }.forEach { record ->
            store.shutOut(info.code, record.id.removePrefix("member:")).onFailure { return Result.failure(it) }
        }
        return store.push(info.code, changes).map { stored ->
            change(session) { engine.markSharedPushed(info.groupId, stored) }
        }
    }

    private fun SharedRecord.isRemovedMember(): Boolean =
        kind == SharedRecordKind.MEMBER && Json.parseToJsonElement(body).jsonObject["removed"]?.jsonPrimitive?.booleanOrNull == true

    private fun setStatus(groupId: String, status: SyncStatus) = _status.update { it + (groupId to status) }

    /** All of it, [PERSONAL] too. */
    private suspend fun refreshGroups(): List<SharedGroupInfo> {
        val all = engine.listSharedGroups().getOrDefault(emptyList())
        _groups.value = all.filter { it.code != PERSONAL }.associateBy { it.groupId }
        return all
    }

    /** One exchange in both directions, for when the app is in the background. False means try again later. */
    suspend fun syncOnce(): Boolean {
        val session = openSession() ?: return true
        return askAndSend(session)
    }

    private suspend fun askAndSend(session: Session): Boolean {
        session.known = withTimeoutOrNull(ANSWER_MS) { session.store.groups().catch { }.firstOrNull() }
        return round(session) && session.known != null
    }

    /**
     * Signs in, and fetches what the account has. Returns how many groups there are, or null when the
     * user changed their mind.
     */
    suspend fun signIn(activity: Activity): Result<Int?> {
        val cloud = cloud ?: return notSetUp()
        val user = cloud.signIn(activity).getOrElse { return Result.failure(it) } ?: return Result.success(null)
        return withContext(NonCancellable) {
            _arriving.value = true
            askAndSend(openSession(user)!!)
            notifyEdited()
            Result.success(_groups.value.size)
        }
    }

    /** True while something on this phone is not online yet, and would be lost by signing out. */
    suspend fun hasUnsaved(): Boolean =
        engine.listGroupsToLeave().getOrDefault(emptyList()).isNotEmpty() ||
            refreshGroups().any { !it.online || engine.sharedChanges(it.groupId).getOrDefault(emptyList()).isNotEmpty() }

    /** Deletes the account and everything only it has, and empties this phone. False when the user changed their mind. */
    suspend fun deleteAccount(activity: Activity): Result<Boolean> {
        val cloud = cloud ?: return notSetUp()
        val isSure = cloud.confirm(activity).getOrElse { return Result.failure(it) }
        val session = openSession()
        if (!isSure || session == null) return Result.success(false)
        return withContext(NonCancellable) {
            // The others in a group keep the expenses and a name to go with them, and need nothing else.
            engine.updateProfile(UpdateProfileRequest(upiId = ""))
            if (!askAndSend(session) || hasUnsaved()) {
                val message = "No connection, so nothing was deleted. Check your internet and try again."
                return@withContext Result.failure(IOException(message))
            }
            // Nothing else may be sent meanwhile, or it would be back the next moment.
            rounds.withLock {
                session.store.erase().fold(onSuccess = { cloud.deleteUser() }, onFailure = { Result.failure(it) })
            }.fold(onSuccess = { signOut().map { true } }, onFailure = { Result.failure(it) })
        }
    }

    /** Empties this phone. The account keeps what is online. */
    suspend fun signOut(): Result<Unit> = withContext(NonCancellable) {
        accountChanges.withLock {
            cloud?.signOut()
            engine.signOut()
        }.onSuccess {
            _status.value = emptyMap()
            refreshGroups()
        }
    }

    /**
     * The code for a link that lets others in: the current one, or a new one if there is none. Like the
     * other changes below, it runs to the end even if the screen that asked is closed meanwhile.
     */
    suspend fun invite(groupId: String): Result<String> = withContext(NonCancellable) {
        val session = openSession() ?: return@withContext Result.failure(IOException("Sign in with Google first."))
        if (_groups.value[groupId]?.online != true) round(session)
        val info = _groups.value[groupId]?.takeIf { it.online }
            ?: return@withContext Result.failure(IOException("No connection. Check your internet and try again."))
        val current = session.store.invite(info.code).getOrElse { return@withContext Result.failure(it) }
        if (current != null) return@withContext Result.success(current)
        engine.newCode().fold(
            onSuccess = { code -> session.store.setInvite(info.code, code).map { code } },
            onFailure = { Result.failure(it) },
        )
    }

    /** From now on the link lets nobody in. Whoever is in the group already stays. */
    suspend fun cancelInvite(groupId: String): Result<Unit> = withContext(NonCancellable) {
        val info = _groups.value[groupId] ?: return@withContext Result.success(Unit)
        openSession()?.store?.setInvite(info.code, null) ?: notSetUp()
    }

    /** Looks up the group whose link or code is somewhere in [text]. Null when there is none in it. */
    suspend fun find(text: String): Result<FoundGroup>? {
        val store = openSession()?.store ?: return notSetUp()
        val invite = engine.findShareCode(text).getOrNull() ?: return null
        val code = store.enter(invite).getOrElse { return Result.failure(it) }
            ?: return Result.failure(IOException("This link does not work any more. Ask for a new one."))
        return store.fetch(code).mapCatching { batch ->
            FoundGroup(code, engine.previewSharedGroup(batch.records).getOrThrow(), batch)
        }
    }

    suspend fun join(found: FoundGroup, memberId: String?, yourName: String?): Result<Group> = withContext(NonCancellable) {
        val request = JoinSharedGroupRequest(
            code = found.code,
            records = found.batch.records,
            memberId = memberId,
            yourName = yourName,
            cursorMs = found.batch.cursorMs,
        )
        engine.joinSharedGroup(request).onSuccess {
            refreshGroups()
            notifyEdited()
        }
    }

    private fun <T> notSetUp(): Result<T> =
        Result.failure(IllegalStateException("Sharing is not set up in this build."))

    private companion object {
        const val RETRY_MS = 15_000L

        /** How long to wait for the server to say which groups the account is in. */
        const val ANSWER_MS = 20_000L

        /** Among the listeners, the one for the list of groups. */
        const val GROUPS = "groups"
    }
}
