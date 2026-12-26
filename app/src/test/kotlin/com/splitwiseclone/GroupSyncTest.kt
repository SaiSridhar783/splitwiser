package com.splitwiseclone

import android.app.Activity
import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.splitwiseclone.bridge.CreateExpenseRequest
import com.splitwiseclone.bridge.CreateGroupRequest
import com.splitwiseclone.bridge.ExpenseCategory
import com.splitwiseclone.bridge.ExpensePayer
import com.splitwiseclone.bridge.GroupType
import com.splitwiseclone.bridge.NativeBridge
import com.splitwiseclone.bridge.RustJniEngine
import com.splitwiseclone.bridge.SplitInput
import com.splitwiseclone.bridge.findOrAddPerson
import com.splitwiseclone.cloud.CloudUser
import com.splitwiseclone.cloud.GroupSync
import com.splitwiseclone.cloud.SyncStatus
import com.splitwiseclone.ui.share.inviteMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.UUID

/** Several phones, each with its own real engine, sharing groups through [PretendServer]. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class GroupSyncTest {

    private val server = PretendServer()
    private val activity by lazy { Robolectric.buildActivity(Activity::class.java).get() }

    private inner class Phone(name: String, signedIn: Boolean = true) {
        private val dir = File(ApplicationProvider.getApplicationContext<Application>().filesDir, UUID.randomUUID().toString())
        val engine = RustJniEngine(dir.apply { mkdirs() }.absolutePath, ioDispatcher = Dispatchers.Unconfined)
        val cloud = server.connect(CloudUser("account-$name", name, "$name@example.com".lowercase()), signedIn)
        val sync = GroupSync(engine, cloud)

        suspend fun balance(groupId: String): Long = engine.getGroupDetail(groupId).getOrThrow().memberBalances
            .filter { it.userId == "u_self" }.sumOf { it.netMinor }

        suspend fun expenses(groupId: String): List<String> =
            engine.getGroupDetail(groupId).getOrThrow().expenses.map { it.description }.sorted()

        suspend fun members(groupId: String): List<String> =
            engine.getGroupDetail(groupId).getOrThrow().members.map { it.name }.sorted()

        suspend fun spend(groupId: String, what: String, total: Long) {
            val people = engine.getGroupDetail(groupId).getOrThrow().members.map { it.id }
            engine.addExpense(
                CreateExpenseRequest(
                    groupId = groupId,
                    description = what,
                    totalMinor = total,
                    currency = "INR",
                    category = ExpenseCategory.DINING,
                    date = "2026-12-20",
                    payers = listOf(ExpensePayer("u_self", total)),
                    splitInput = SplitInput.Equal(people),
                ),
            ).getOrThrow()
            sync.notifyEdited()
        }
    }

    @Before
    fun setUp() = assumeTrue("Build the engine first: cargo build -p splitwise-ffi", NativeBridge.isLoaded)

    private fun TestScope.openApp(phone: Phone) = backgroundScope.launch { phone.sync.run() }.also { runCurrent() }

    /** Asha shares "Goa" with Rahul in it, and Rahul joins from his own phone. */
    private suspend fun TestScope.shareGoa(asha: Phone, rahul: Phone): String {
        asha.sync.signIn(activity).getOrThrow()
        val friend = asha.engine.findOrAddPerson("Rahul", emptyList()).getOrThrow()
        val group = asha.engine.createGroup(
            CreateGroupRequest("Goa", GroupType.TRIP, listOf("u_self", friend.id), defaultCurrency = "INR"),
        ).getOrThrow()
        asha.spend(group.id, "Dinner", 1_000)
        val code = asha.sync.share(group.id, null).getOrThrow()

        rahul.sync.signIn(activity).getOrThrow()
        val found = rahul.sync.find(inviteMessage("Goa", code))!!.getOrThrow()
        assertEquals(listOf("Asha", "Rahul"), found.preview.members.map { it.name }.sorted())
        rahul.sync.join(found, friend.id, null).getOrThrow()
        runCurrent()
        return group.id
    }

    @Test
    fun editsAppearOnTheOtherPhoneStraightAway() = runTest {
        val asha = Phone("Asha")
        val rahul = Phone("Rahul")
        openApp(asha)
        openApp(rahul)
        val goa = shareGoa(asha, rahul)
        assertEquals(500L, asha.balance(goa))
        assertEquals(-500L, rahul.balance(goa))
        assertEquals("Asha", asha.engine.getProfile().getOrThrow().name)

        rahul.spend(goa, "Taxi", 400)
        runCurrent()
        assertEquals(listOf("Dinner", "Taxi"), asha.expenses(goa))
        assertEquals(300L, asha.balance(goa))
        assertEquals(2, asha.sync.groups.value.getValue(goa).joinedCount)
        assertEquals(SyncStatus.SAVED, rahul.sync.status.value[goa])
    }

    @Test
    fun offlineEditsWaitAndThenMerge() = runTest {
        val asha = Phone("Asha")
        val rahul = Phone("Rahul")
        openApp(asha)
        openApp(rahul)
        val goa = shareGoa(asha, rahul)

        rahul.cloud.online.value = false
        rahul.spend(goa, "Boat", 600)
        asha.spend(goa, "Snacks", 200)
        runCurrent()
        assertEquals(SyncStatus.OFFLINE, rahul.sync.status.value[goa])
        assertEquals(listOf("Boat", "Dinner"), rahul.expenses(goa))
        assertEquals(listOf("Dinner", "Snacks"), asha.expenses(goa))

        rahul.cloud.online.value = true
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(listOf("Boat", "Dinner", "Snacks"), rahul.expenses(goa))
        assertEquals(listOf("Boat", "Dinner", "Snacks"), asha.expenses(goa))
        assertEquals(-rahul.balance(goa), asha.balance(goa))
        assertEquals(SyncStatus.SAVED, rahul.sync.status.value[goa])
    }

    @Test
    fun editsMadeJustBeforeClosingAreSentInTheBackground() = runTest {
        val asha = Phone("Asha")
        val rahul = Phone("Rahul")
        val goa = shareGoa(asha, rahul)
        asha.spend(goa, "Lunch", 300) // nothing is running, as if the app had just been closed
        assertTrue(asha.sync.syncOnce())
        assertTrue(rahul.sync.syncOnce())
        assertEquals(listOf("Dinner", "Lunch"), rahul.expenses(goa))
    }

    @Test
    fun signingInOnANewPhoneBringsSharedGroupsBack() = runTest {
        val asha = Phone("Asha")
        val rahul = Phone("Rahul")
        val goa = shareGoa(asha, rahul)

        val newPhone = Phone("Rahul", signedIn = false)
        assertEquals(1, newPhone.sync.signIn(activity).getOrThrow())
        assertEquals(-500L, newPhone.balance(goa))
        assertEquals(listOf("Asha", "Rahul"), newPhone.members(goa))
        assertEquals("Signing in again finds nothing new", 0, newPhone.sync.signIn(activity).getOrThrow())
    }

    @Test
    fun aGroupLeftOnPurposeStaysAway() = runTest {
        val asha = Phone("Asha")
        val rahul = Phone("Rahul")
        openApp(rahul)
        val goa = shareGoa(asha, rahul)
        rahul.sync.stopSharing(goa).getOrThrow()
        runCurrent()
        assertEquals(listOf("Dinner"), rahul.expenses(goa)) // the copy stays
        assertNull(rahul.sync.groups.value[goa])
        assertEquals(0, Phone("Rahul", signedIn = false).sync.signIn(activity).getOrThrow())
    }

    @Test
    fun signingOutPausesSyncing() = runTest {
        val asha = Phone("Asha")
        val rahul = Phone("Rahul")
        openApp(asha)
        openApp(rahul)
        val goa = shareGoa(asha, rahul)
        rahul.sync.signOut()
        asha.spend(goa, "Snacks", 200)
        runCurrent()
        assertEquals(SyncStatus.SIGNED_OUT, rahul.sync.status.value[goa])
        assertEquals(listOf("Dinner"), rahul.expenses(goa))
        rahul.sync.signIn(activity).getOrThrow()
        runCurrent()
        assertEquals(listOf("Dinner", "Snacks"), rahul.expenses(goa))
    }

    @Test
    fun aFailedShareLeavesNothingBehindAndAWrongCodeSaysSo() = runTest {
        val asha = Phone("Asha")
        asha.sync.signIn(activity).getOrThrow()
        val group = asha.engine.createGroup(CreateGroupRequest("Flat", GroupType.HOME, listOf("u_self"))).getOrThrow()
        asha.cloud.online.value = false
        assertTrue(asha.sync.share(group.id, null).isFailure)
        assertTrue(asha.engine.listSharedGroups().getOrThrow().isEmpty())

        asha.cloud.online.value = true
        assertNull(asha.sync.find("just a normal message"))
        val unknown = asha.sync.find("BCDFGH-JKLMNP-QRSTVW-XYZ234")
        assertNotNull(unknown)
        assertTrue(unknown!!.isFailure)
    }
}
