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
import com.google.firebase.auth.AuthCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.firestoreSettings
import com.google.firebase.firestore.memoryCacheSettings
import com.splitwiseclone.BuildConfig
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await

/** Google sign-in, and Cloud Firestore. The engine already stores everything on the phone, so Firestore's own disk cache is off. */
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

    override suspend fun signIn(activity: Activity): Result<CloudUser?> = withGoogle(activity) { credential ->
        val result = auth.signInWithCredential(credential).await()
        // The listener only hears of it a moment later.
        result.user.toCloudUser().also { _user.value = it }
    }

    override suspend fun confirm(activity: Activity): Result<Boolean> = withGoogle(activity) { credential ->
        val user = auth.currentUser ?: throw IOException("Sign in with Google first.")
        try {
            user.reauthenticate(credential).await()
        } catch (e: FirebaseAuthException) {
            if (e.errorCode != "ERROR_USER_MISMATCH") throw e
            throw IOException("That was a different Google account, so nothing was deleted.", e)
        }
        true
    }.map { it ?: false }

    override suspend fun deleteUser(): Result<Unit> = try {
        auth.currentUser?.delete()?.await()
        _user.value = null
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(IOException("Your account could not be deleted. Check your internet and try again.", e))
    }

    /** Lets the user pick an account and uses it. Null when they changed their mind. */
    private suspend fun <T> withGoogle(activity: Activity, use: suspend (AuthCredential) -> T): Result<T?> = try {
        val option = GetSignInWithGoogleOption.Builder(BuildConfig.FIREBASE_WEB_CLIENT).build()
        val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
        val credential = CredentialManager.create(activity).getCredential(activity, request).credential
        val token = GoogleIdTokenCredential.createFrom(credential.data).idToken
        Result.success(use(GoogleAuthProvider.getCredential(token, null)))
    } catch (e: GetCredentialCancellationException) {
        Result.success(null)
    } catch (e: NoCredentialException) {
        Result.failure(IOException("Add a Google account to this phone first, in its Settings app.", e))
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        Result.failure(e)
    } catch (e: Exception) {
        Result.failure(IOException("Could not sign in with Google. ${e.message.orEmpty()}".trim(), e))
    }

    override suspend fun signOut() {
        auth.signOut()
        // The listener only hears of it a moment later.
        _user.value = null
        // Otherwise the next sign-in would quietly pick the same account again.
        runCatching { CredentialManager.create(app.applicationContext).clearCredentialState(ClearCredentialStateRequest()) }
    }

    override fun storeOf(user: CloudUser): AccountStore = FirestoreStore(db, user.id)

    companion object {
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
