package com.splitwiseclone.cloud

import android.app.Activity
import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.firestoreSettings
import com.google.firebase.firestore.memoryCacheSettings
import com.google.firebase.firestore.snapshots
import com.splitwiseclone.BuildConfig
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout

/**
 * Keeps each record at `groups/{code}/records/{id}` in Cloud Firestore. Who may do what is decided by
 * `firestore.rules`. The engine already stores everything on the phone, so Firestore's own disk
 * cache is off.
 */
class FirestoreGroupCloud private constructor(private val app: FirebaseApp) : GroupCloud {

    private val auth = FirebaseAuth.getInstance(app)
    private val db = FirebaseFirestore.getInstance(app).apply {
        firestoreSettings = firestoreSettings { setLocalCacheSettings(memoryCacheSettings {}) }
    }

    private val _user = MutableStateFlow(auth.currentUser.toCloudUser())
    override val user: StateFlow<CloudUser?> = _user.asStateFlow()

    init {
        auth.addAuthStateListener { _user.value = it.currentUser.toCloudUser() }
    }

    private fun FirebaseUser?.toCloudUser(): CloudUser? =
        this?.takeUnless { it.isAnonymous }?.let { CloudUser(it.uid, it.displayName, it.email) }

    override suspend fun signIn(activity: Activity): Result<CloudUser?> = try {
        val option = GetSignInWithGoogleOption.Builder(BuildConfig.FIREBASE_WEB_CLIENT).build()
        val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
        val credential = CredentialManager.create(activity).getCredential(activity, request).credential
        val token = GoogleIdTokenCredential.createFrom(credential.data).idToken
        val result = auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
        Result.success(result.user.toCloudUser())
    } catch (e: GetCredentialCancellationException) {
        Result.success(null)
    } catch (e: NoCredentialException) {
        Result.failure(IOException("Add a Google account to this phone first, in its Settings app.", e))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(IOException("Could not sign in with Google. ${e.message.orEmpty()}".trim(), e))
    }

    override suspend fun signOut() {
        auth.signOut()
        // Otherwise the next sign-in would quietly pick the same account again.
        runCatching { CredentialManager.create(app.applicationContext).clearCredentialState(ClearCredentialStateRequest()) }
    }

    private fun records(code: String): CollectionReference =
        db.collection("groups").document(code).collection("records")

    private fun myGroups(): CollectionReference {
        val id = _user.value?.id ?: throw IOException("Sign in with Google first.")
        return db.collection("users").document(id).collection("groups")
    }

    override suspend fun remember(group: RememberedGroup): Result<Unit> = online {
        myGroups().document(group.code).set(mapOf("member" to group.memberId)).await()
    }

    override suspend fun forget(code: String): Result<Unit> = online {
        myGroups().document(code).delete().await()
    }

    override suspend fun remembered(): Result<List<RememberedGroup>> = online {
        fromServer(myGroups()).mapNotNull { document ->
            document.getString("member")?.let { RememberedGroup(document.id, it) }
        }
    }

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

    override suspend fun fetch(code: String): Result<CloudBatch> = online {
        fromServer(records(code)).toBatch(cursorMs = 0L)
    }

    /**
     * Phones cut the connection of an app in the background. Until Firestore has reconnected it turns
     * every request down at once, so keep asking for a moment.
     */
    private suspend fun fromServer(query: Query): List<DocumentSnapshot> {
        repeat(RECONNECT_TRIES) {
            try {
                return query.get(Source.SERVER).await().documents
            } catch (e: FirebaseFirestoreException) {
                if (e.code != FirebaseFirestoreException.Code.UNAVAILABLE) throw e
            }
            delay(RECONNECT_MS)
        }
        throw IOException(NO_CONNECTION)
    }

    override fun changes(code: String, cursorMs: Long): Flow<CloudBatch> = flow {
        // Two phones can write in the same instant and be seen in either order, so look back a little.
        // Seeing a record twice does no harm.
        val since = Timestamp(Date((cursorMs - OVERLAP_MS).coerceAtLeast(0L)))
        emitAll(
            records(code).whereGreaterThan("at", since).orderBy("at", Query.Direction.ASCENDING).snapshots()
                .map { snapshot -> snapshot.documentChanges.map { it.document }.toBatch(cursorMs) },
        )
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
        // Its own messages are written for programmers.
        val isOffline = e.code == FirebaseFirestoreException.Code.UNAVAILABLE
        Result.failure(IOException(if (isOffline) NO_CONNECTION else "That did not work. Try again in a moment.", e))
    } catch (e: Exception) {
        Result.failure(e)
    }

    companion object {
        private const val PARALLEL_WRITES = 10
        private const val OVERLAP_MS = 60_000L
        private const val TIMEOUT_MS = 30_000L
        private const val RECONNECT_TRIES = 12
        private const val RECONNECT_MS = 1_000L
        private const val NO_CONNECTION = "No connection. Check your internet and try again."

        /** Null when the app was built without `app/google-services.json`; sharing is then not offered. */
        fun create(context: Context): FirestoreGroupCloud? {
            if (BuildConfig.FIREBASE_PROJECT.isEmpty() || BuildConfig.FIREBASE_WEB_CLIENT.isEmpty()) return null
            val options = FirebaseOptions.Builder()
                .setProjectId(BuildConfig.FIREBASE_PROJECT)
                .setApplicationId(BuildConfig.FIREBASE_APP)
                .setApiKey(BuildConfig.FIREBASE_KEY)
                .build()
            return FirestoreGroupCloud(FirebaseApp.initializeApp(context, options))
        }
    }
}
