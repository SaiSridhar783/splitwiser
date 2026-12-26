package com.splitwiseclone.cloud

import android.app.Activity
import com.splitwiseclone.bridge.SharedRecord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import java.io.IOException

/** Records that arrived from the server, and the server time of the newest one. */
data class CloudBatch(val records: List<SharedRecord>, val cursorMs: Long)

data class CloudUser(val id: String, val name: String?, val email: String?)

/** The code under which an account keeps what is in no group. */
const val PERSONAL = "personal"

/** The server refused: you are not in this group, or not any more. */
class NotAllowedException : IOException("You are not in this group any more.")

/** Google accounts, and where each of them keeps everything. */
interface GroupCloud {
    /** Whoever is signed in. */
    val user: StateFlow<CloudUser?>

    /** Lets the user pick a Google account. Null when they changed their mind. */
    suspend fun signIn(activity: Activity): Result<CloudUser?>
    suspend fun signOut()

    fun storeOf(user: CloudUser): AccountStore
}

/** Where one account keeps everything. Only people who are in a group can use what is under its code. */
interface AccountStore {
    /** Stores each record unless the server already has a newer version. Returns the ones it stored. */
    suspend fun push(code: String, records: List<SharedRecord>): Result<List<SharedRecord>>

    /** What changed after [cursorMs]; from 0 that is everything. */
    suspend fun fetch(code: String, cursorMs: Long = 0L): Result<CloudBatch>

    /** Changes after [cursorMs], then further ones as they happen. Fails when the connection does. */
    fun changes(code: String, cursorMs: Long): Flow<CloudBatch>

    /** The groups this account is in and which member it is in each, by code, now and whenever that changes. */
    fun groups(): Flow<Map<String, String>>

    /** Puts you in the group as [member]. The group is made if it is new, or [old]: from before groups had people. */
    suspend fun open(code: String, member: String, old: Boolean): Result<Unit>
    suspend fun isIn(code: String): Result<Boolean>
    suspend fun leave(code: String): Result<Unit>

    /** Ends a member's access. If they had joined, the current link stops working too, as they may still have it. */
    suspend fun shutOut(code: String, member: String): Result<Unit>

    suspend fun invite(code: String): Result<String?>

    /** Replaces the group's invite. The one before stops working, also for whoever opened it but has not joined. */
    suspend fun setInvite(code: String, invite: String?): Result<Unit>

    /** Uses an invite. Gives the group's code, or null if the invite does not work. */
    suspend fun enter(invite: String): Result<String?>
}
