package com.splitwiseclone.cloud

import android.app.Activity
import com.splitwiseclone.bridge.Group
import com.splitwiseclone.bridge.JoinSharedGroupRequest
import com.splitwiseclone.bridge.SharedGroupInfo
import com.splitwiseclone.bridge.SharedGroupPreview
import com.splitwiseclone.bridge.SplitwiseEngine
import com.splitwiseclone.bridge.UpdateProfileRequest
import com.splitwiseclone.bridge.User
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentLinkedQueue

enum class SyncStatus { SAVING, SAVED, OFFLINE, SIGNED_OUT }

/** New installs call the owner "You", which means nothing on anyone else's phone. */
internal fun User?.needsName(): Boolean = this == null || name.isBlank() || name.equals("You", ignoreCase = true)

/** A group found by its code, not joined yet. */
class FoundGroup(val code: String, val preview: SharedGroupPreview, internal val batch: CloudBatch)

/**
 * Keeps shared groups the same on every phone. The engine decides what changed and how to merge;
 * this carries records between it and [cloud]. Edits made without a connection wait in the engine.
 */
class GroupSync(private val engine: SplitwiseEngine, private val cloud: GroupCloud?) {

    /** False when the app was built without a server. */
    val available: Boolean = cloud != null

    /** The Google account in use, or null. */
    val user: StateFlow<CloudUser?> = cloud?.user ?: MutableStateFlow(null)

    private val _groups = MutableStateFlow<Map<String, SharedGroupInfo>>(emptyMap())

    /** Shared groups on this phone, by group id. */
    val groups: StateFlow<Map<String, SharedGroupInfo>> = _groups.asStateFlow()

    private val _status = MutableStateFlow<Map<String, SyncStatus>>(emptyMap())
    val status: StateFlow<Map<String, SyncStatus>> = _status.asStateFlow()

    private val _incoming = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Fires after someone else's change was merged in. */
    val incoming: SharedFlow<Unit> = _incoming.asSharedFlow()

    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val toForget = ConcurrentLinkedQueue<String>()

    /** Call after any edit; sends whatever changed. */
    fun notifyEdited() {
        wake.trySend(Unit)
    }

    /** Listens and sends until cancelled. Run it while the app is on screen. */
    suspend fun run() {
        val cloud = cloud ?: return
        coroutineScope {
            val listeners = mutableMapOf<String, Job>()
            // Fires straight away, and again whenever someone signs in or out.
            launch { cloud.user.collect { notifyEdited() } }
            for (signal in wake) {
                val shared = refreshGroups()
                if (cloud.user.value == null) {
                    listeners.values.forEach { it.cancel() }
                    listeners.clear()
                    shared.keys.forEach { setStatus(it, SyncStatus.SIGNED_OUT) }
                    continue
                }
                (listeners.keys - shared.keys).forEach { listeners.remove(it)?.cancel() }
                shared.values.forEach { info ->
                    if (listeners[info.groupId]?.isActive != true) {
                        listeners[info.groupId] = launch { listen(cloud, info) }
                    }
                }
                val notForgotten = generateSequence { toForget.poll() }.toList()
                    .filter { cloud.forget(it).isFailure }
                toForget.addAll(notForgotten)
                if (shared.values.map { send(cloud, it) }.contains(false) || notForgotten.isNotEmpty()) {
                    launch {
                        delay(RETRY_MS)
                        notifyEdited()
                    }
                }
            }
        }
    }

    private suspend fun listen(cloud: GroupCloud, info: SharedGroupInfo) {
        cloud.changes(info.code, info.cursorMs)
            // The retry that follows the failed send starts a new listener.
            .catch {
                setStatus(info.groupId, SyncStatus.OFFLINE)
                delay(RETRY_MS)
                notifyEdited()
            }
            .collect { batch -> merge(info.groupId, batch) }
    }

    private suspend fun merge(groupId: String, batch: CloudBatch) {
        if (batch.records.isEmpty()) return
        if (engine.applySharedRecords(groupId, batch.records, batch.cursorMs).getOrDefault(false)) {
            refreshGroups()
            _incoming.tryEmit(Unit)
        }
    }

    /** True once the server has everything from this phone. */
    private suspend fun send(cloud: GroupCloud, info: SharedGroupInfo): Boolean {
        val changes = engine.sharedChanges(info.groupId).getOrElse { return true }
        if (changes.isNotEmpty()) {
            setStatus(info.groupId, SyncStatus.SAVING)
            val stored = cloud.push(info.code, changes).getOrElse {
                setStatus(info.groupId, SyncStatus.OFFLINE)
                return false
            }
            engine.markSharedPushed(info.groupId, stored)
        }
        setStatus(info.groupId, SyncStatus.SAVED)
        return true
    }

    private fun setStatus(groupId: String, status: SyncStatus) = _status.update { it + (groupId to status) }

    private suspend fun refreshGroups(): Map<String, SharedGroupInfo> {
        val shared = engine.listSharedGroups().getOrDefault(emptyList()).associateBy { it.groupId }
        _groups.value = shared
        return shared
    }

    /** One exchange with the server, for when the app is in the background. False means try again later. */
    suspend fun syncOnce(): Boolean {
        val cloud = cloud ?: return true
        if (cloud.user.value == null) return true
        return refreshGroups().values.map { info ->
            val fetched = cloud.fetch(info.code).getOrNull()
            if (fetched != null) merge(info.groupId, fetched)
            fetched != null && send(cloud, info)
        }.all { it }
    }

    /**
     * Signs in and brings back the groups this account is already in. Returns how many came back, or
     * null when the user changed their mind.
     */
    suspend fun signIn(activity: Activity): Result<Int?> {
        val cloud = cloud ?: return notSetUp()
        val user = cloud.signIn(activity).getOrElse { return Result.failure(it) } ?: return Result.success(null)
        engine.getProfile().onSuccess { me ->
            // Fill in what is missing, but keep a name the user chose.
            engine.updateProfile(
                UpdateProfileRequest(
                    name = user.name?.takeIf { it.isNotBlank() && me.needsName() },
                    email = user.email?.takeIf { me.email.isNullOrBlank() },
                ),
            )
        }
        refreshGroups().values.forEach { cloud.remember(RememberedGroup(it.code, it.selfMemberId)) }
        val back = cloud.remembered().getOrElse { return Result.failure(it) }.count { restore(cloud, it) }
        notifyEdited()
        return Result.success(back)
    }

    private suspend fun restore(cloud: GroupCloud, group: RememberedGroup): Boolean {
        if (_groups.value.values.any { it.code == group.code }) return false
        val batch = cloud.fetch(group.code).getOrNull() ?: return false
        val request = JoinSharedGroupRequest(
            code = group.code,
            records = batch.records,
            memberId = group.memberId,
            cursorMs = batch.cursorMs,
        )
        return engine.joinSharedGroup(request).isSuccess.also { refreshGroups() }
    }

    suspend fun signOut() {
        cloud?.signOut()
    }

    /**
     * Puts a group online and returns the code that lets others in. Like the other changes below, it
     * runs to the end even if the screen that asked is closed meanwhile.
     */
    suspend fun share(groupId: String, yourName: String?): Result<String> = withContext(NonCancellable) {
        val cloud = cloud ?: return@withContext notSetUp()
        val info = engine.shareGroup(groupId, yourName).getOrElse { return@withContext Result.failure(it) }
        val sent = engine.sharedChanges(groupId).mapCatching { changes -> cloud.push(info.code, changes).getOrThrow() }
        sent.fold(
            onSuccess = {
                engine.markSharedPushed(groupId, it)
                cloud.remember(RememberedGroup(info.code, info.selfMemberId))
                refreshGroups()
                notifyEdited()
                Result.success(info.code)
            },
            // A code that leads nowhere would only confuse people, so do not leave it half shared.
            onFailure = {
                engine.stopSharing(groupId)
                Result.failure(it)
            },
        )
    }

    /** Looks up the group whose code is somewhere in [text]. Null when there is no code in it. */
    suspend fun find(text: String): Result<FoundGroup>? {
        val cloud = cloud ?: return notSetUp()
        val code = engine.findShareCode(text).getOrNull() ?: return null
        return cloud.fetch(code).mapCatching { batch ->
            FoundGroup(code, engine.previewSharedGroup(batch.records).getOrThrow(), batch)
        }
    }

    suspend fun join(found: FoundGroup, memberId: String?, yourName: String?): Result<Group> = withContext(NonCancellable) {
        engine.joinSharedGroup(
            JoinSharedGroupRequest(
                code = found.code,
                records = found.batch.records,
                memberId = memberId,
                yourName = yourName,
                cursorMs = found.batch.cursorMs,
            ),
        ).onSuccess { group ->
            refreshGroups()[group.id]?.let { cloud?.remember(RememberedGroup(it.code, it.selfMemberId)) }
            notifyEdited()
        }
    }

    /** Leaves the group as it is on this phone and on everyone else's, but no longer connected. */
    suspend fun stopSharing(groupId: String): Result<Unit> = withContext(NonCancellable) {
        val info = _groups.value[groupId]
        engine.stopSharing(groupId).map {
            info?.let { toForget.add(it.code) }
            refreshGroups()
            notifyEdited()
        }
    }

    /** Call when a group is deleted from this phone, so that it does not come back at the next sign-in. */
    fun onGroupDeleted(groupId: String) {
        _groups.value[groupId]?.let { toForget.add(it.code) }
        notifyEdited()
    }

    private fun <T> notSetUp(): Result<T> =
        Result.failure(IllegalStateException("Sharing is not set up in this build."))

    private companion object {
        const val RETRY_MS = 15_000L
    }
}
