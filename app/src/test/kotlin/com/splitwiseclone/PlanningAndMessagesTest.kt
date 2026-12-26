package com.splitwiseclone

import com.splitwiseclone.bridge.CreateGroupRequest
import com.splitwiseclone.bridge.CurrencyAmount
import com.splitwiseclone.bridge.DebtEdge
import com.splitwiseclone.bridge.ExpenseCategory
import com.splitwiseclone.bridge.FriendDetail
import com.splitwiseclone.bridge.Group
import com.splitwiseclone.bridge.GroupDetail
import com.splitwiseclone.bridge.GroupType
import com.splitwiseclone.bridge.MonthlyTrendPoint
import com.splitwiseclone.bridge.PaymentMethod
import com.splitwiseclone.bridge.SplitMode
import com.splitwiseclone.bridge.User
import com.splitwiseclone.ui.components.dueIn
import com.splitwiseclone.ui.components.friendlyDate
import com.splitwiseclone.ui.friends.reminderMessage
import com.splitwiseclone.ui.groups.GroupDetailViewModel
import com.splitwiseclone.ui.groups.GroupsListViewModel
import com.splitwiseclone.ui.groups.balancesMessage
import com.splitwiseclone.ui.insights.continuousMonths
import com.splitwiseclone.ui.plan.BudgetsViewModel
import com.splitwiseclone.ui.settle.SettleUpViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
class PlanningAndMessagesTest {

    private val dispatcher = StandardTestDispatcher()
    private val engine = FakeSplitwiseEngine()
    private val today = LocalDate.of(2026, 12, 26)

    private val me = User(id = "u_self", name = "Priya Rao", upiId = "priya@upi", isCurrentUser = true)
    private val alex = User(id = "u_alex", name = "Alex Rivera")

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun datesReadTheWayPeopleSayThem() {
        assertEquals("Today", friendlyDate("2026-12-26", today))
        assertEquals("Yesterday", friendlyDate("2026-12-25", today))
        assertEquals("3 Nov", friendlyDate("2026-11-03", today))
        assertEquals("3 Nov 2025", friendlyDate("2025-11-03", today))
        assertEquals("not a date", friendlyDate("not a date", today))

        assertEquals("Due today", dueIn("2026-12-26", today))
        assertEquals("In 6 days", dueIn("2027-01-01", today))
        assertEquals("2 days overdue", dueIn("2026-12-24", today))
        assertEquals("15 Jan 2027", dueIn("2027-01-15", today))
    }

    @Test
    fun monthsWithoutSpendingStillTakeUpSpace() {
        val points = listOf("2026-08", "2026-11", "2026-12").map { MonthlyTrendPoint(month = it, totalSpentMinor = 5) }
        val filled = continuousMonths(points, limit = 8)
        assertEquals(listOf("2026-08", "2026-09", "2026-10", "2026-11", "2026-12"), filled.map { it.month })
        assertEquals(0L, filled[1].totalSpentMinor)
        assertEquals(listOf("2026-11", "2026-12"), continuousMonths(points, limit = 2).map { it.month })
        assertTrue(continuousMonths(emptyList(), limit = 8).isEmpty())
    }

    @Test
    fun sharedBalancesNameEveryoneIncludingYou() {
        val detail = GroupDetail(
            group = Group(id = "g", name = "Goa Trip"),
            totalSpentByCurrency = listOf(CurrencyAmount("INR", 500_000)),
            activeDebts = listOf(DebtEdge("u_alex", "u_self", "INR", 120_000, "g")),
        )
        val people = listOf(me, alex).associateBy { it.id }
        assertEquals(
            "Goa Trip\nSpent so far: ₹5,000.00\n\nTo settle up:\nAlex Rivera pays Priya Rao ₹1,200.00",
            balancesMessage(detail, me.id, people).replace("\r\n", "\n"),
        )
        assertTrue(balancesMessage(detail.copy(activeDebts = emptyList()), me.id, people).endsWith("Everyone is settled up."))
    }

    @Test
    fun remindersMentionUpiOnlyWhenRupeesAreOwed() {
        val rupees = FriendDetail(user = alex, balancesByCurrency = listOf(CurrencyAmount("INR", 50_000)))
        assertEquals(
            "Hi Alex, a quick reminder that you owe me ₹500.00. My UPI ID is priya@upi. Thanks!",
            reminderMessage(rupees, me),
        )
        val mixed = FriendDetail(
            user = alex,
            balancesByCurrency = listOf(CurrencyAmount("USD", 4_000), CurrencyAmount("EUR", -900)),
        )
        assertEquals(
            "Hi Alex, a quick reminder that you owe me \$40.00 (and I owe you €9.00). Thanks!",
            reminderMessage(mixed, me),
        )
    }

    @Test
    fun budgetsRejectNonsenseAndReplaceTheSameCategory() = runTest(dispatcher) {
        val vm = BudgetsViewModel(engine)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.isLoading)

        var saved = 0
        vm.save(ExpenseCategory.DINING, "abc", "USD") { saved++ }
        vm.save(ExpenseCategory.DINING, "0", "USD") { saved++ }
        advanceUntilIdle()
        assertNotNull(vm.uiState.value.errorMessage)
        assertEquals(0, saved)

        vm.save(ExpenseCategory.DINING, "100", "USD") { saved++ }
        vm.save(ExpenseCategory.DINING, "150", "USD") { saved++ }
        vm.save(null, "2000", "USD") { saved++ }
        advanceUntilIdle()
        assertEquals(3, saved)
        assertNull(vm.uiState.value.errorMessage)
        assertEquals(
            setOf(ExpenseCategory.DINING to 15_000L, null to 200_000L),
            vm.uiState.value.budgets.map { it.budget.category to it.budget.amountMinor }.toSet(),
        )

        vm.delete(vm.uiState.value.budgets.first().budget.id) {}
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.budgets.size)
    }

    @Test
    fun peopleCanBeAddedToAGroupByName() = runTest(dispatcher) {
        val group = engine.createGroup(CreateGroupRequest("Flat", GroupType.HOME, listOf("u_self"))).getOrThrow()
        val vm = GroupDetailViewModel(engine, group.id)
        advanceUntilIdle()
        val friendsBefore = engine.listFriends().getOrThrow().size

        vm.addPerson("Rahul Verma")
        advanceUntilIdle()
        assertTrue(vm.uiState.value.detail!!.members.any { it.name == "Rahul Verma" })
        assertEquals(friendsBefore + 1, engine.listFriends().getOrThrow().size)

        // The same name again would be ambiguous, so it is refused instead of added twice.
        vm.addPerson("rahul verma")
        advanceUntilIdle()
        assertTrue(vm.uiState.value.errorMessage!!.contains("already in this group"))
        assertEquals(friendsBefore + 1, engine.listFriends().getOrThrow().size)

        // In another group the same name means the same person.
        val lists = GroupsListViewModel(engine)
        advanceUntilIdle()
        var created: String? = null
        lists.createGroup(
            name = "Goa",
            groupType = GroupType.TRIP,
            memberIds = emptyList(),
            newPeople = listOf("Rahul Verma", "Sana"),
            simplifyDebts = true,
            defaultSplitMode = SplitMode.EQUAL,
            defaultCurrency = "INR",
        ) { created = it }
        advanceUntilIdle()
        val goa = engine.getGroupDetail(created!!).getOrThrow()
        assertEquals(3, goa.members.size)
        assertEquals(friendsBefore + 2, engine.listFriends().getOrThrow().size)
    }

    @Test
    fun settlingWithAFriendGoesThroughTheEngineInOneStep() = runTest(dispatcher) {
        val vm = SettleUpViewModel(engine)
        vm.initialize(friendId = "u_alex")
        advanceUntilIdle()
        assertEquals("u_alex", vm.uiState.value.friend?.user?.id)

        vm.selectPaymentMethod(PaymentMethod.BANK_TRANSFER)
        vm.settleFriendInFull()
        advanceUntilIdle()
        assertEquals("u_alex", engine.lastSettleFriend?.friendId)
        assertEquals(PaymentMethod.BANK_TRANSFER, engine.lastSettleFriend?.paymentMethod)
        assertNull(engine.lastRecordedSettlement)
        assertTrue(vm.uiState.value.settledSuccess)
    }
}
