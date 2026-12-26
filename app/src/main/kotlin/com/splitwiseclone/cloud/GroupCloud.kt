package com.splitwiseclone.cloud

import android.app.Activity
import com.splitwiseclone.bridge.SharedRecord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** Records that arrived from the server, and the server time of the newest one. */
data class CloudBatch(val records: List<SharedRecord>, val cursorMs: Long)

data class CloudUser(val id: String, val name: String?, val email: String?)

/** A group somebody is in, and which member they are. Kept with their account. */
data class RememberedGroup(val code: String, val memberId: String)

/** Where shared groups are kept online. A group's code is its address: whoever has it can use it. */
interface GroupCloud {
    /** Whoever is signed in. Nothing below works while this is null. */
    val user: StateFlow<CloudUser?>

    /** Lets the user pick a Google account. Null when they changed their mind. */
    suspend fun signIn(activity: Activity): Result<CloudUser?>
    suspend fun signOut()

    /** Stores each record unless the server already has a newer version. Returns the ones it stored. */
    suspend fun push(code: String, records: List<SharedRecord>): Result<List<SharedRecord>>

    /** The whole group. Empty if there is nothing under this code. */
    suspend fun fetch(code: String): Result<CloudBatch>

    /** Changes after [cursorMs], then further ones as they happen. Fails when the connection does. */
    fun changes(code: String, cursorMs: Long): Flow<CloudBatch>

    suspend fun remember(group: RememberedGroup): Result<Unit>
    suspend fun forget(code: String): Result<Unit>
    suspend fun remembered(): Result<List<RememberedGroup>>
}
