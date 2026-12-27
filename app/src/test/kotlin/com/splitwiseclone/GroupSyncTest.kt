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
import com.splitwiseclone.bridge.UpdateExpenseRequest
import com.splitwiseclone.bridge.UpdateProfileRequest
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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

    private fun account(name: String) = CloudUser("account-$name", name, "$name@example.com".lowercase())

    private inner class Phone(name: String, signedIn: Boolean = true) {
        private val dir = File(ApplicationProvider.getApplicationContext<Application>().filesDir, UUID.randomUUID().toString())
        val engine = RustJniEngine(dir.apply { mkdirs() }.absolutePath, ioDispatcher = Dispatchers.Unconfined)
        val cloud = server.connect(account(name), signedIn)
        val sync = GroupSync(engine, cloud)

        suspend fun balance(groupId: String): Long = engine.getGroupDetail(groupId).getOrThrow().memberBalances
            .filter { it.userId == "u_self" }.sumOf { it.netMinor }

        suspend fun expenses(groupId: String): List<String> =
            engine.getGroupDetail(groupId).getOrThrow().expenses.map { it.description }.sorted()

        suspend fun members(groupId: String): List<String> =
            engine.getGroupDetail(groupId).getOrThrow().members.map { it.name }.sorted()

        suspend fun groupNames(): List<String> = engine.listGroups(includeArchived = true).getOrThrow().map { it.group.name }

        suspend fun spend(groupId: String, what: String, total: Long) =
            spend(groupId, what, total, engine.getGroupDetail(groupId).getOrThrow().members.map { it.id })

        suspend fun changeDinner(groupId: String, total: Long) {
            val dinner = engine.getGroupDetail(groupId).getOrThrow().expenses.single()
            engine.updateExpense(
                UpdateExpenseRequest(
                    id = dinner.id,
                    groupId = groupId,
                    description = dinner.description,
                    totalMinor = total,
                    currency = dinner.currency,
                    category = dinner.category,
                    date = dinner.date,
                    payers = listOf(ExpensePayer("u_self", total)),
                    splitInput = SplitInput.Equal(listOf("u_self")),
                ),
            ).getOrThrow()
            sync.notifyEdited()
        }

        suspend fun spendAlone(friendId: String, what: String, total: Long) = spend(null, what, total, listOf("u_self", friendId))

        private suspend fun spend(groupId: String?, what: String, total: Long, people: List<String>) {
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
        val code = asha.sync.invite(group.id).getOrThrow()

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
    fun anEditMadeAfterOpeningOfflineDoesNotBeatALaterOne() = runTest {
        val asha = Phone("Asha")
        val rahul = Phone("Rahul")
        openApp(asha)
        val rahulsApp = openApp(rahul)
        val goa = shareGoa(asha, rahul)

        rahulsApp.cancel()
        rahul.cloud.online.value = false
        rahul.changeDinner(goa, 2_000)
        openApp(rahul)
        // The engine goes by the real clock.
        Thread.sleep(5)
        asha.changeDinner(goa, 3_000)
        runCurrent()
        Thread.sleep(5)
        rahul.cloud.online.value = true
        advanceTimeBy(60_000)
        runCurrent()
        for (phone in listOf(asha, rahul)) {
            assertEquals(3_000L, phone.engine.getGroupDetail(goa).getOrThrow().expenses.single().totalMinor)
        }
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
    fun everythingIsThereOnANewPhone() = runTest {
        val asha = Phone("Asha")
        val rahul = Phone("Rahul")
        val goa = shareGoa(asha, rahul)
        val max = rahul.engine.findOrAddPerson("Max", emptyList()).getOrThrow()
        rahul.spendAlone(max.id, "Cinema", 800)
        assertTrue(rahul.sync.syncOnce())
        assertFalse(rahul.sync.hasUnsaved())

        val newPhone = Phone("Rahul", signedIn = false)
        assertEquals(1, newPhone.sync.signIn(activity).getOrThrow())
        assertFalse(newPhone.sync.arriving.value)
        assertEquals(-500L, newPhone.balance(goa))
        assertEquals(listOf("Asha", "Rahul"), newPhone.members(goa))
        assertEquals(400L, newPhone.engine.listFriends().getOrThrow().single { it.user.id == max.id }.balancesByCurrency.single().amountMinor)
    }

    @Test
    fun signingOutEmptiesThePhoneAndSigningInFillsItAgain() = runTest {
        val asha = Phone("Asha")
        val rahul = Phone("Rahul")
        openApp(asha)
        openApp(rahul)
        val goa = shareGoa(asha, rahul)
        rahul.sync.signOut().getOrThrow()
        runCurrent()
        assertTrue(rahul.groupNames().isEmpty())
        assertTrue(rahul.engine.listFriends().getOrThrow().isEmpty())
        asha.spend(goa, "Snacks", 200)
        runCurrent()
        assertTrue(rahul.groupNames().isEmpty())

        // Someone else borrows the phone.
        rahul.cloud.account = account("Zoe")
        assertEquals(0, rahul.sync.signIn(activity).getOrThrow())
        runCurrent()
        assertTrue(rahul.groupNames().isEmpty())
        assertEquals("Zoe", rahul.engine.getProfile().getOrThrow().name)
        rahul.sync.signOut().getOrThrow()

        rahul.cloud.account = account("Rahul")
        assertEquals(1, rahul.sync.signIn(activity).getOrThrow())
        runCurrent()
        assertEquals(listOf("Dinner", "Snacks"), rahul.expenses(goa))
        assertEquals("Rahul", rahul.engine.getProfile().getOrThrow().name)
    }

    @Test
    fun deletingTheAccountLeavesOnlyWhatOthersShare() = runTest {
        val asha = Phone("Asha")
        val rahul = Phone("Rahul")
        openApp(asha)
        openApp(rahul)
        val goa = shareGoa(asha, rahul)
        rahul.engine.updateProfile(UpdateProfileRequest(upiId = "rahul@bank")).getOrThrow()
        val max = rahul.engine.findOrAddPerson("Max", emptyList()).getOrThrow()
        rahul.spendAlone(max.id, "Cinema", 800)
        rahul.engine.createGroup(CreateGroupRequest("Flat", GroupType.HOME, listOf("u_self"))).getOrThrow()
        rahul.sync.notifyEdited()
        runCurrent()
        assertTrue(listOf("Cinema", "Flat", "rahul@bank").all { it in server.contents() })

        rahul.cloud.online.value = false
        assertTrue(rahul.sync.deleteAccount(activity).isFailure)
        assertEquals(listOf("Flat", "Goa"), rahul.groupNames())
        rahul.cloud.online.value = true

        assertEquals(true, rahul.sync.deleteAccount(activity).getOrThrow())
        advanceTimeBy(60_000)
        runCurrent()
        assertNull(rahul.sync.user.value)
        assertTrue(rahul.groupNames().isEmpty())
        assertTrue(rahul.engine.listFriends().getOrThrow().isEmpty())
        assertTrue(listOf("Cinema", "Flat", "rahul@bank", "account-Rahul").none { it in server.contents() })

        assertEquals(listOf("Asha", "Rahul"), asha.members(goa))
        assertEquals(500L, asha.balance(goa))
        assertEquals(0, rahul.sync.signIn(activity).getOrThrow())
    }

    @Test
    fun aDeletedGroupStaysAwayEvenWhenDeletedOffline() = runTest {
        val asha = Phone("Asha")
        asha.sync.signIn(activity).getOrThrow()
        val flat = asha.engine.createGroup(CreateGroupRequest("Flat", GroupType.HOME, listOf("u_self"))).getOrThrow()
        assertTrue(asha.sync.syncOnce())
        val other = Phone("Asha", signedIn = false)
        assertEquals(1, other.sync.signIn(activity).getOrThrow())

        asha.cloud.online.value = false
        asha.engine.deleteGroup(flat.id).getOrThrow()
        assertFalse(asha.sync.syncOnce())
        assertTrue(asha.sync.hasUnsaved())
        asha.cloud.online.value = true
        assertTrue(asha.sync.syncOnce())
        assertTrue(asha.groupNames().isEmpty())
        assertTrue(other.sync.syncOnce())
        assertTrue(other.groupNames().isEmpty())
    }

    @Test
    fun aCancelledLinkLetsNobodyInAndANewOneDoes() = runTest {
        val asha = Phone("Asha")
        val rahul = Phone("Rahul")
        val goa = shareGoa(asha, rahul)
        assertTrue(rahul.sync.syncOnce())
        val old = asha.sync.invite(goa).getOrThrow()
        assertEquals("The link stays the same until it is cancelled", old, asha.sync.invite(goa).getOrThrow())

        asha.sync.cancelInvite(goa).getOrThrow()
        val max = Phone("Max")
        assertTrue(max.sync.find(old)!!.exceptionOrNull()!!.message!!.contains("does not work any more"))
        val next = asha.sync.invite(goa).getOrThrow()
        assertNotEquals(old, next)
        assertTrue(max.sync.find(old)!!.isFailure)
        assertEquals("Goa", max.sync.find(next)!!.getOrThrow().preview.name)

        rahul.spend(goa, "Taxi", 400)
        assertTrue(rahul.sync.syncOnce())
        assertTrue(asha.sync.syncOnce())
        assertEquals(listOf("Dinner", "Taxi"), asha.expenses(goa))
    }

    @Test
    fun whoeverIsTakenOutLosesTheGroup() = runTest {
        val asha = Phone("Asha")
        val rahul = Phone("Rahul")
        openApp(rahul)
        val goa = shareGoa(asha, rahul)
        val removed = mutableListOf<String>()
        backgroundScope.launch { rahul.sync.removedFrom.collect { removed += it } }
        val link = asha.sync.invite(goa).getOrThrow()
        assertTrue(asha.sync.syncOnce())

        val friend = asha.engine.listFriends().getOrThrow().single().user.id
        val dinner = asha.engine.getGroupDetail(goa).getOrThrow().expenses.single().id
        asha.engine.deleteExpense(dinner).getOrThrow()
        asha.engine.removeGroupMember(goa, friend).getOrThrow()
        assertTrue(asha.sync.syncOnce())
        advanceTimeBy(60_000)
        runCurrent()
        assertTrue(rahul.groupNames().isEmpty())
        assertEquals(listOf("Goa"), removed)
        assertTrue(rahul.sync.find(link)!!.isFailure)
        assertEquals(setOf("account-Asha"), server.peopleIn(asha.sync.groups.value.getValue(goa).code))
    }

    @Test
    fun aGroupFromBeforeLinksCouldBeCancelledStillOpens() = runTest {
        val before = Phone("Asha")
        before.engine.updateProfile(UpdateProfileRequest(name = "Asha")).getOrThrow()
        val temp = before.engine.createGroup(CreateGroupRequest("Temp", GroupType.TRIP, listOf("u_self"))).getOrThrow()
        val info = before.engine.shareGroup(temp.id, null).getOrThrow()
        server.addOld("account-Asha", info.code, info.selfMemberId, before.engine.sharedChanges(temp.id).getOrThrow())

        val asha = Phone("Asha", signedIn = false)
        assertEquals(1, asha.sync.signIn(activity).getOrThrow())
        assertEquals(listOf("Temp"), asha.groupNames())
        // The link that was sent back then works until it is cancelled.
        assertEquals("Temp", Phone("Rahul").sync.find(info.code)!!.getOrThrow().preview.name)
        asha.sync.cancelInvite(temp.id).getOrThrow()
        assertTrue(Phone("Max").sync.find(info.code)!!.isFailure)
    }

    @Test
    fun withoutAConnectionThereIsNoLinkAndAWrongCodeSaysSo() = runTest {
        val asha = Phone("Asha")
        asha.sync.signIn(activity).getOrThrow()
        val group = asha.engine.createGroup(CreateGroupRequest("Flat", GroupType.HOME, listOf("u_self"))).getOrThrow()
        asha.cloud.online.value = false
        assertTrue(asha.sync.invite(group.id).isFailure)
        asha.cloud.online.value = true
        assertTrue(asha.sync.invite(group.id).isSuccess)

        assertNull(asha.sync.find("just a normal message"))
        val unknown = asha.sync.find("BCDFGH-JKLMNP-QRSTVW-XYZ234")
        assertNotNull(unknown)
        assertTrue(unknown!!.isFailure)
    }
}
