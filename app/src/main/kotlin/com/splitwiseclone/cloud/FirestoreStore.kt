package com.splitwiseclone.cloud

import com.google.firebase.Timestamp
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.snapshots
import com.splitwiseclone.bridge.SharedRecord
import com.splitwiseclone.bridge.SharedRecordKind
import java.io.IOException
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNot
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout

/**
 * One account's view of Cloud Firestore, the same place the website uses. Who may do what is decided
 * by `firestore.rules`. Keep it in step with `web/src/store.ts`, whose tests run against those rules.
 */
class FirestoreStore(private val db: FirebaseFirestore, private val uid: String) : AccountStore {

    private val mine = db.collection("users").document(uid).collection("groups")

    private fun group(code: String): DocumentReference = db.collection("groups").document(code)
    private fun people(code: String): CollectionReference = group(code).collection("people")
    private fun me(code: String): DocumentReference = people(code).document(uid)
    private fun inviteAt(invite: String): DocumentReference = db.collection("invites").document(invite)
    private fun records(code: String): CollectionReference =
        if (code == PERSONAL) db.collection("users").document(uid).collection("records") else group(code).collection("records")

    override suspend fun push(code: String, records: List<SharedRecord>): Result<List<SharedRecord>> = online {
        val target = records(code)
        records.chunked(PARALLEL_WRITES).flatMap { chunk ->
            coroutineScope { chunk.map { async { it.takeIf { put(target, it) } } }.awaitAll() }
        }.filterNotNull()
    }

    private suspend fun put(target: CollectionReference, record: SharedRecord): Boolean =
        db.runTransaction { transaction ->
            val document = target.document(record.id)
            val current = transaction.get(document).getLong("version")
            val isNewer = current == null || record.version > current
            if (isNewer) {
                transaction.set(
                    document,
                    mapOf(
                        "kind" to record.kind.wire,
                        "version" to record.version,
                        "by" to record.by,
                        "body" to record.body,
                        "at" to FieldValue.serverTimestamp(),
                    ),
                )
            }
            isNewer
        }.await()

    override suspend fun fetch(code: String, cursorMs: Long): Result<CloudBatch> = online {
        val query = if (cursorMs == 0L) records(code) else since(code, cursorMs)
        reconnecting { query.get(Source.SERVER).await() }.documents.toBatch(cursorMs)
    }

    override fun changes(code: String, cursorMs: Long): Flow<CloudBatch> = flow {
        emitAll(
            since(code, cursorMs).snapshots()
                .map { snapshot -> snapshot.documentChanges.map { it.document }.toBatch(cursorMs) },
        )
    }

    // Two phones can write in the same instant and be seen in either order, so look back a little.
    // Seeing a record twice does no harm.
    private fun since(code: String, cursorMs: Long): Query =
        records(code).whereGreaterThan("at", Timestamp(Date((cursorMs - OVERLAP_MS).coerceAtLeast(0L))))
            .orderBy("at", Query.Direction.ASCENDING)

    override fun groups(): Flow<Map<String, String>> = mine.snapshots(MetadataChanges.INCLUDE)
        // Without a connection the list looks empty, which must not be taken for having no groups.
        .filterNot { it.metadata.isFromCache || it.metadata.hasPendingWrites() }
        .map { snapshot -> snapshot.documents.associate { it.id to it.getString("member").orEmpty() } }

    override suspend fun open(code: String, member: String, old: Boolean): Result<Unit> = online {
        val batch = db.batch().set(mine.document(code), mapOf("member" to member))
        when {
            read(me(code)).exists() -> batch.update(me(code), "member", member)
            old && read(inviteAt(code)).exists() -> batch.set(me(code), mapOf("member" to member, "invite" to code))
            else -> {
                // Links made before groups had people contain the code itself, so it becomes the first invite.
                batch.set(group(code), mapOf("owner" to uid, "invite" to code.takeIf { old }))
                batch.set(me(code), mapOf("member" to member))
                if (old) batch.set(inviteAt(code), mapOf("group" to code))
            }
        }
        batch.commit().await()
    }

    override suspend fun claim(code: String, member: String): Result<Unit> = online {
        val entry = group(code).collection("members").document(member)
        if (read(entry).getString("uid") != uid) entry.set(mapOf("uid" to uid)).await()
    }.unlessNotAllowed()

    override suspend fun isIn(code: String): Result<Boolean> = online { read(me(code)).exists() }

    override suspend fun leave(code: String): Result<Unit> {
        val gone = runCatching {
            if (isAlone(code)) {
                // Without a link nobody else can come in while the group is being deleted.
                if (online { read(group(code)).exists() }.getOrThrow()) setInvite(code, null).getOrThrow()
                if (isAlone(code)) {
                    wipe(group(code).collection("records"))
                    wipe(group(code).collection("members"))
                    online { group(code).delete().await() }.getOrThrow()
                }
            }
            online { me(code).delete().await() }.getOrThrow()
        }
        // Taken out already, if that is not allowed.
        gone.onFailure { if (it !is NotAllowedException) return Result.failure(it) }
        return online { mine.document(code).delete().await() }
    }

    private suspend fun isAlone(code: String): Boolean =
        online { readAll(people(code)) }.getOrThrow().all { it.id == uid || it.getString("member") == null }

    /** Deletes everything in a collection that is ours to delete, a few at a time. */
    private suspend fun wipe(target: CollectionReference) {
        online { readAll(target) }.getOrThrow().chunked(PARALLEL_WRITES).forEach { some ->
            coroutineScope { some.map { async { online<Unit> { it.reference.delete().await() }.unlessNotAllowed() } }.awaitAll() }
                .forEach { it.getOrThrow() }
        }
    }

    private fun Result<Unit>.unlessNotAllowed(): Result<Unit> =
        if (exceptionOrNull() is NotAllowedException) Result.success(Unit) else this

    override suspend fun erase(): Result<Unit> = runCatching {
        online { readAll(mine) }.getOrThrow().forEach { leave(it.id).getOrThrow() }
        wipe(records(PERSONAL))
    }

    override suspend fun shutOut(code: String, member: String): Result<Unit> = online {
        val others = readAll(people(code).whereEqualTo("member", member)).filter { it.id != uid }
        others.forEach { it.reference.delete().await() }
        if (others.isNotEmpty()) replaceInvite(code, null)
    }

    override suspend fun invite(code: String): Result<String?> = online { read(group(code)).getString("invite") }

    override suspend fun setInvite(code: String, invite: String?): Result<Unit> = online { replaceInvite(code, invite) }

    private suspend fun replaceInvite(code: String, invite: String?) {
        val old = read(group(code)).getString("invite")
        val batch = db.batch().update(group(code), "invite", invite)
        old?.let { batch.delete(inviteAt(it)) }
        invite?.let { batch.set(inviteAt(it), mapOf("group" to code)) }
        // Opening a link already lets someone look. Whoever left it at that goes with the link.
        readAll(people(code)).filter { it.getString("member") == null && it.id != uid }.forEach { batch.delete(it.reference) }
        batch.commit().await()
    }

    override suspend fun enter(invite: String): Result<String?> = online {
        val code = read(inviteAt(invite)).getString("group") ?: return@online null
        if (!read(me(code)).exists()) me(code).set(mapOf("invite" to invite)).await()
        code
    }

    private suspend fun read(document: DocumentReference): DocumentSnapshot =
        reconnecting { document.get(Source.SERVER).await() }

    private suspend fun readAll(query: Query): List<DocumentSnapshot> =
        reconnecting { query.get(Source.SERVER).await() }.documents

    /**
     * Phones cut the connection of an app in the background. Until Firestore has reconnected it turns
     * every request down at once, so keep asking for a moment.
     */
    private suspend fun <T> reconnecting(ask: suspend () -> T): T {
        repeat(RECONNECT_TRIES) {
            try {
                return ask()
            } catch (e: FirebaseFirestoreException) {
                if (e.code != FirebaseFirestoreException.Code.UNAVAILABLE) throw e
            }
            delay(RECONNECT_MS)
        }
        throw IOException(NO_CONNECTION)
    }

    private fun List<DocumentSnapshot>.toBatch(cursorMs: Long): CloudBatch = CloudBatch(
        records = mapNotNull { document ->
            SharedRecord(
                id = document.id,
                kind = SharedRecordKind.entries.firstOrNull { it.wire == document.getString("kind") }
                    ?: return@mapNotNull null,
                version = document.getLong("version") ?: return@mapNotNull null,
                by = document.getString("by") ?: return@mapNotNull null,
                body = document.getString("body") ?: return@mapNotNull null,
            )
        },
        cursorMs = mapNotNull { it.getTimestamp("at")?.toDate()?.time }.plus(cursorMs).max(),
    )

    private suspend fun <T> online(block: suspend () -> T): Result<T> = try {
        Result.success(withTimeout(TIMEOUT_MS) { block() })
    } catch (e: TimeoutCancellationException) {
        Result.failure(IOException(NO_CONNECTION, e))
    } catch (e: CancellationException) {
        throw e
    } catch (e: FirebaseFirestoreException) {
        Result.failure(
            when (e.code) {
                FirebaseFirestoreException.Code.PERMISSION_DENIED -> NotAllowedException()
                FirebaseFirestoreException.Code.UNAVAILABLE -> IOException(NO_CONNECTION, e)
                // Its own messages are written for programmers.
                else -> IOException("That did not work. Try again in a moment.", e)
            },
        )
    } catch (e: Exception) {
        Result.failure(e)
    }

    private companion object {
        const val PARALLEL_WRITES = 10
        const val OVERLAP_MS = 60_000L
        const val TIMEOUT_MS = 30_000L
        const val RECONNECT_TRIES = 12
        const val RECONNECT_MS = 1_000L
        const val NO_CONNECTION = "No connection. Check your internet and try again."
    }
}
