package com.splitwiseclone

import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import com.splitwiseclone.bridge.CreateExpenseRequest
import com.splitwiseclone.bridge.ExpenseCategory
import com.splitwiseclone.bridge.ExpensePayer
import com.splitwiseclone.bridge.Group
import com.splitwiseclone.bridge.SplitInput
import com.splitwiseclone.bridge.SplitwiseEngine
import com.splitwiseclone.bridge.findOrAddPerson
import android.app.Application
import android.graphics.Bitmap
import android.os.Looper
import androidx.activity.ComponentDialog
import androidx.compose.material3.Surface
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.core.view.drawToBitmap
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureRoboImage
import com.splitwiseclone.bridge.CreateGroupRequest
import com.splitwiseclone.bridge.GroupType
import com.splitwiseclone.bridge.NativeBridge
import com.splitwiseclone.bridge.RecurrenceFrequency
import com.splitwiseclone.bridge.RustJniEngine
import com.splitwiseclone.bridge.SplitMode
import com.splitwiseclone.bridge.UpdateProfileRequest
import com.splitwiseclone.cloud.CloudUser
import com.splitwiseclone.cloud.GroupSync
import com.splitwiseclone.platform.AppLockManager
import com.splitwiseclone.platform.ExportShareHelper
import com.splitwiseclone.platform.PaymentIntentHelper
import com.splitwiseclone.platform.ReceiptStorage
import com.splitwiseclone.platform.ReminderScheduler
import com.splitwiseclone.ui.components.monthTitle
import com.splitwiseclone.ui.navigation.SplitwiseNavHost
import com.splitwiseclone.ui.share.inviteMessage
import com.splitwiseclone.ui.theme.SplitwiseCloneTheme
import com.splitwiseclone.ui.theme.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.time.Duration
import java.time.LocalDate
import java.time.YearMonth

private const val PHONE = "w411dp-h891dp-420dpi"
private const val TALL_PHONE = "w411dp-h1900dp-320dpi"
private const val TABLET = "w1000dp-h700dp-240dpi"

/**
 * Drives the whole app on the JVM: real screens, real navigation and the real Rust engine with its
 * sample data. Each step also saves a picture to `build/screens`.
 *
 * Needs the engine built for this computer first (`cargo build -p splitwise-ffi`); without it the
 * tests are skipped.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = TALL_PHONE)
class ScreenRenderTest {

    @get:Rule
    val compose = createComposeRule()

    private lateinit var engine: RustJniEngine
    private lateinit var container: AppContainer

    @Before
    fun setUp() {
        assumeTrue("Build the engine first: cargo build -p splitwise-ffi", NativeBridge.isLoaded)
        val context = ApplicationProvider.getApplicationContext<Application>()
        engine = newEngine("engine")
        container = AppContainer(
            engine = engine,
            receiptStorage = ReceiptStorage(context),
            exportShareHelper = ExportShareHelper(context),
            paymentIntentHelper = PaymentIntentHelper(context),
            appLockManager = AppLockManager(context),
            reminderScheduler = ReminderScheduler(context),
        )
    }

    private fun newEngine(folder: String): RustJniEngine {
        val dir = File(ApplicationProvider.getApplicationContext<Application>().filesDir, folder).apply { mkdirs() }
        return RustJniEngine(dir.absolutePath, ioDispatcher = Dispatchers.Unconfined)
    }

    private fun AppContainer.copyWith(sync: GroupSync) = AppContainer(
        engine, receiptStorage, exportShareHelper, paymentIntentHelper, appLockManager, reminderScheduler, sync,
    )

    private fun launch(theme: ThemeMode = ThemeMode.LIGHT, sampleData: Boolean = true, invitation: String? = null) {
        if (sampleData) runBlocking { engine.loadSampleData().getOrThrow() }
        compose.setContent {
            SplitwiseCloneTheme(theme) { Surface { SplitwiseNavHost(container, invitation = invitation) } }
        }
        compose.waitForIdle()
    }

    @OptIn(ExperimentalRoborazziApi::class)
    private fun shoot(name: String, window: SemanticsMatcher = isRoot()) {
        compose.waitForIdle()
        val file = File(System.getProperty("screens.dir")!!, "$name.png").apply { parentFile!!.mkdirs() }
        compose.onAllNodes(window).onFirst()
            .captureRoboImage(file, RoborazziOptions(taskType = RoborazziTaskType.Record))
    }

    /**
     * Opens a dialog that contains a text field, saves its picture and closes it. Robolectric never
     * reports "idle" while such a dialog is open (a bare Material one does the same), so this goes
     * around the usual waiting.
     */
    private fun shootFormDialog(name: String, open: SemanticsNodeInteraction) {
        fun settle() = repeat(40) {
            Snapshot.sendApplyNotifications()
            compose.mainClock.advanceTimeByFrame()
            shadowOf(Looper.getMainLooper()).idle()
        }
        open.performClick()
        settle()
        val dialog = checkNotNull(ShadowDialog.getLatestDialog()) { "$name did not open a dialog" }
        assertTrue(dialog.isShowing)
        val file = File(System.getProperty("screens.dir")!!, "$name.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use {
            dialog.window!!.decorView.drawToBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        (dialog as ComponentDialog).onBackPressedDispatcher.onBackPressed()
        settle()
        assertTrue("$name closes", !dialog.isShowing)
        compose.waitForIdle()
    }

    /** Previews and suggestions follow typing after a short pause. */
    private fun letTypingSettle() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        compose.waitForIdle()
    }

    private fun tapText(text: String) {
        // Something scrolled out of sight can still be "clicked" here with no effect, so check first.
        compose.onAllNodesWithText(text).onFirst().assertIsDisplayed().performClick()
        compose.waitForIdle()
    }

    private fun tapIcon(description: String) {
        compose.onNodeWithContentDescription(description).assertIsDisplayed().performClick()
        compose.waitForIdle()
    }

    private fun tabs(theme: ThemeMode, prefix: String) {
        launch(theme)
        compose.onNodeWithText("Overall, you are owed").assertIsDisplayed()
        shoot("$prefix-groups")
        listOf("Friends", "Activity", "Account").forEach { tab ->
            tapText(tab)
            shoot("$prefix-${tab.lowercase()}")
        }
    }

    @Test
    fun tabsLight() = tabs(ThemeMode.LIGHT, "light")

    @Test
    fun tabsDark() = tabs(ThemeMode.DARK, "dark")

    @Test
    @Config(qualifiers = PHONE)
    fun homeOnAnOrdinaryPhone() {
        launch()
        shoot("phone-home")
        tapIcon("Add expense")
        shoot("phone-new-expense")
    }

    @Test
    @Config(qualifiers = TABLET)
    fun tabletUsesASideRail() {
        launch()
        shoot("tablet-home")
        tapText("Groups")
        compose.onNodeWithText("Goa Beach Trip").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = PHONE)
    fun largeTextStaysUsable() {
        RuntimeEnvironment.setFontScale(1.6f)
        launch()
        shoot("large-text-home")
        tapText("Groups")
        shoot("large-text-groups")
        tapText("Goa Beach Trip")
        shoot("large-text-group")
        RuntimeEnvironment.setFontScale(1f)
    }

    @Test
    fun firstRunOffersAWayIn() {
        launch(sampleData = false)
        compose.onNodeWithText("Split your first bill").assertIsDisplayed()
        shoot("first-run-home")
        shootFormDialog("first-run-new-group", compose.onNodeWithText("Create a group"))
        tapText("Try it with sample data")
        compose.onNodeWithText("Overall, you are owed").assertIsDisplayed()
    }

    @Test
    fun aNewGroupAndExpenseWorkWithoutAnyFriends() {
        val group = runBlocking {
            engine.createGroup(CreateGroupRequest("Flat", GroupType.HOME, listOf("u_self"))).getOrThrow()
        }
        launch(sampleData = false)
        tapText(group.name)
        shoot("first-run-group")
        shootFormDialog("first-run-group-people", compose.onNodeWithText("Add people"))

        tapIcon("Add expense")
        // Tapping the chosen group again lets go of it.
        tapText("Flat")
        compose.onNode(hasSetTextAction() and hasText("Add someone by name")).performTextInput("Rahul Verma")
        tapIcon("Add this person")
        compose.onNodeWithContentDescription("Amount").performTextInput("500")
        compose.onNode(hasSetTextAction() and hasText("What was it for?")).performTextInput("Groceries")
        letTypingSettle()
        shoot("first-run-expense")
        tapText("Save expense")
        letTypingSettle()
        val rahul = runBlocking { engine.listFriends().getOrThrow() }.single()
        assertEquals("Rahul Verma", rahul.user.name)
        assertEquals(25_000L, rahul.balancesByCurrency.single().amountMinor)
    }

    /** A group with two friends and a dinner in it. */
    private suspend fun SplitwiseEngine.addGoaTrip(): Group {
        val friends = listOf("Rohan Mehta", "Maya Chen").map { findOrAddPerson(it, emptyList()).getOrThrow().id }
        val everyone = listOf("u_self") + friends
        val group = createGroup(CreateGroupRequest("Goa Beach Trip", GroupType.TRIP, everyone)).getOrThrow()
        addExpense(
            CreateExpenseRequest(
                groupId = group.id,
                description = "Sunset dinner",
                totalMinor = 480_000,
                currency = "INR",
                category = ExpenseCategory.DINING,
                date = "2026-12-20",
                payers = listOf(ExpensePayer("u_self", 480_000)),
                splitInput = SplitInput.Equal(everyone),
            ),
        ).getOrThrow()
        return group
    }

    /** Asha's phone, with that group online. */
    private fun PretendServer.ashaWithGoaTrip(): Pair<GroupSync, String> = runBlocking {
        val engine = newEngine("owner")
        val group = engine.addGoaTrip()
        val sync = GroupSync(engine, connect(CloudUser("asha", "Asha", null)))
        sync to sync.invite(group.id).getOrThrow()
    }

    @Test
    fun aGroupCanBeSharedAndSignedOutOfAndIntoAgain() {
        val server = PretendServer()
        val asha = server.connect(CloudUser("asha", "Asha", "asha@example.com"), signedIn = false)
        container = container.copyWith(GroupSync(engine, asha))
        val goa = runBlocking { engine.addGoaTrip() }
        launch(sampleData = false)
        tapText("Goa Beach Trip")
        shoot("light-group-not-shared")
        tapText("Invite others")
        tapText("Continue with Google")
        letTypingSettle()
        compose.onNodeWithText("Send invitation").assertIsDisplayed()
        shoot("light-invite", isDialog())
        val first = runBlocking { container.sync.invite(goa.id).getOrThrow() }
        tapText("Cancel this link")
        letTypingSettle()
        compose.onNodeWithText("The link no longer works. Everyone who already joined is still in the group.").assertIsDisplayed()
        shoot("light-invite-cancelled", isDialog())
        tapText("Make a new link")
        letTypingSettle()
        compose.onNodeWithText("Send invitation").assertIsDisplayed()
        tapText("Done")

        val link = runBlocking { container.sync.invite(goa.id).getOrThrow() }
        val rohan = GroupSync(newEngine("rohan"), server.connect(CloudUser("rohan", "Rohan", null)))
        runBlocking {
            assertTrue(rohan.find(first)!!.isFailure)
            assertTrue(rohan.syncOnce())
            rohan.join(rohan.find(link)!!.getOrThrow(), goa.memberIds[1], null).getOrThrow()
            assertTrue(rohan.syncOnce())
        }
        letTypingSettle()
        compose.onNodeWithText("Shared with 1 other person").assertIsDisplayed()
        shoot("light-group-shared")

        tapIcon("Back")
        tapText("Account")
        compose.onAllNodesWithText("asha@example.com").onFirst().assertIsDisplayed()
        compose.onNodeWithText("Saved online").assertIsDisplayed()
        shoot("light-account-signed-in")
        tapText("Sign out")
        shoot("light-sign-out", isDialog())
        compose.onNode(hasText("Sign out") and hasAnyAncestor(isDialog()) and hasClickAction()).performClick()
        letTypingSettle()
        compose.onNodeWithText("Sign in with Google").assertIsDisplayed()
        tapText("Groups")
        compose.onNodeWithText("Goa Beach Trip").assertDoesNotExist()
        compose.onNodeWithText("Split your first bill").assertIsDisplayed()
        shoot("light-signed-out-home")
        tapText("Sign in with Google")
        letTypingSettle()
        compose.onNodeWithText("Goa Beach Trip").assertIsDisplayed()

        tapText("Account")
        compose.onNodeWithText("Asha").assertIsDisplayed()
        tapText("Delete account")
        shoot("light-delete-account", isDialog())
        tapText("Continue with Google")
        letTypingSettle()
        compose.onNodeWithText("Sign in with Google").assertIsDisplayed()
        tapText("Groups")
        compose.onNodeWithText("Split your first bill").assertIsDisplayed()
        // Rohan still has the group, and nothing else is left.
        assertTrue(runBlocking { rohan.syncOnce() })
        assertEquals(setOf("rohan"), server.peopleIn(rohan.groups.value.getValue(goa.id).code))
        assertTrue("account asha" !in server.contents())
    }

    @Test
    fun severalCurrenciesCanBeShownAsOne() {
        launch()
        tapText("Tokyo & Paris")
        compose.onNodeWithText("Show all in ₹ INR").assertIsDisplayed()
        shoot("light-currencies-each")
        tapText("Show all in ₹ INR")
        letTypingSettle()
        compose.onNodeWithText("Show each currency").assertIsDisplayed()
        shoot("light-currencies-one")
        tapText("Balances")
        shoot("light-currencies-one-balances")
        tapText("Totals")
        shoot("light-currencies-one-totals")
        tapIcon("Back")
        shoot("light-currencies-one-groups")
        tapText("Friends")
        shoot("light-currencies-one-friends")
        tapText("Account")
        shootFormDialog("light-exchange-rates", compose.onNodeWithText("Exchange rates"))
        assertTrue(runBlocking { engine.getSettings().getOrThrow() }.singleCurrency)
    }

    @Test
    fun aNewPersonCanJoinWithAnInvitation() {
        val server = PretendServer()
        val (_, code) = server.ashaWithGoaTrip()
        val account = server.connect(CloudUser("sana", "Sana", null), signedIn = false)
        container = container.copyWith(GroupSync(engine, account))
        launch(sampleData = false)
        tapText("Join with a code")
        shoot("light-join-sign-in")
        tapText("Continue with Google")
        letTypingSettle()
        compose.onNode(hasSetTextAction()).performTextInput(inviteMessage("Goa Beach Trip", code))
        letTypingSettle()
        compose.onNodeWithText("Which one is you?").assertIsDisplayed()
        tapText("Maya Chen")
        shoot("light-join")
        tapText("Join group")
        letTypingSettle()
        compose.onNodeWithText("Sunset dinner").assertIsDisplayed()
        shoot("light-joined-group")
    }

    @Test
    fun anInvitationLinkLeadsStraightToJoining() {
        val server = PretendServer()
        val (_, code) = server.ashaWithGoaTrip()
        val account = server.connect(CloudUser("maya", "Maya", null), signedIn = false)
        container = container.copyWith(GroupSync(engine, account))
        runBlocking { engine.updateProfile(UpdateProfileRequest(name = "Maya")).getOrThrow() }
        launch(sampleData = false, invitation = inviteMessage("Goa Beach Trip", code).substringAfter('\n'))
        // The connection is not back yet when the link opens the app.
        account.online.value = false
        account.signIn()
        letTypingSettle()
        account.online.value = true
        tapText("Try again")
        letTypingSettle()
        // Her name is in the group, so all that is left is one button.
        tapText("Join group")
        letTypingSettle()
        compose.onNodeWithText("Sunset dinner").assertIsDisplayed()
    }

    @Test
    fun groupShowsExpensesAndBalances() {
        launch()
        tapText("Groups")
        tapText("Goa Beach Trip")
        shoot("light-group-expenses")
        tapText("Balances")
        compose.onNodeWithText("Payments to make").assertIsDisplayed()
        shoot("light-group-balances")
        tapText("Totals")
        compose.onNodeWithText("Total group spending").assertIsDisplayed()
        compose.onNodeWithText("+₹3,292.86").assertIsDisplayed()
        shoot("light-group-totals")
        tapText("December")
        tapIcon("More group options")
        shootFormDialog("light-group-edit", compose.onNodeWithText("Edit group"))
    }

    @Test
    fun settlingWithAFriendClearsTheirGroupsToo() {
        launch()
        tapText("Friends")
        tapText("Alex Rivera")
        shoot("light-friend")
        tapText("Settle up")
        shoot("light-settle-friend")
        tapText("Settle everything")
        compose.onNodeWithContentDescription("You are settled up").assertIsDisplayed()
        shoot("light-friend-settled")

        val groups = runBlocking { engine.listGroups(includeArchived = true).getOrThrow() }
        groups.forEach { summary ->
            val detail = runBlocking { engine.getGroupDetail(summary.group.id).getOrThrow() }
            val between = detail.activeDebts.filter {
                setOf(it.fromUserId, it.toUserId) == setOf("u_self", "u_alex")
            }
            assertEquals(summary.group.name, emptyList<Any>(), between)
        }
    }

    @Test
    fun upiPaymentShowsAQrCode() {
        launch()
        tapText("Groups")
        tapText("Goa Beach Trip")
        tapText("Settle up")
        compose.onAllNodesWithText("UPI").onFirst().performScrollTo()
        tapText("UPI")
        shoot("light-settle-group")
        tapText("QR code")
        compose.onNodeWithText("Works with any UPI app", substring = true).assertIsDisplayed()
        shoot("light-upi-qr", isDialog())
    }

    @Test
    fun quickAddFillsTheFormAndSaves() {
        launch()
        compose.onAllNodes(hasSetTextAction()).onFirst()
            .performTextInput("Seafood dinner 1800 with Alex and Zoe in Goa yesterday")
        shoot("light-quick-add")
        tapIcon("Add this expense")
        compose.onNodeWithText("Zoe could not be matched", substring = true).assertIsDisplayed()
        letTypingSettle()
        shoot("light-quick-add-form")
        tapText("Save expense")
        compose.onNodeWithText("Seafood dinner added").assertIsDisplayed()
        tapText("View")
        shoot("light-expense")

        val saved = runBlocking { engine.listExpenses().getOrThrow() }.first { it.description == "Seafood dinner" }
        assertEquals(180_000L, saved.totalMinor)
        assertEquals("INR", saved.currency)
        assertEquals("g_goa", saved.groupId)
        assertEquals(setOf("u_self", "u_alex"), saved.shares.map { it.userId }.toSet())

        // Adding it again starts from the same details but makes a second expense.
        tapIcon("More expense options")
        tapText("Add again")
        letTypingSettle()
        tapText("Save expense")
        val copies = runBlocking { engine.listExpenses().getOrThrow() }.filter { it.description == "Seafood dinner" }
        assertEquals(2, copies.size)
        assertEquals(1, copies.map { it.totalMinor to it.shares }.distinct().size)
    }

    @Test
    fun expenseFormSplitsAndSuggestsACategory() {
        launch()
        tapIcon("Add expense")
        tapText("Maya Chen")
        compose.onNodeWithContentDescription("Amount").performTextInput("90")
        compose.onNode(hasSetTextAction() and hasText("What was it for?")).performTextInput("Pizza night")
        letTypingSettle()
        compose.onNodeWithText("Dining").assertIsDisplayed()
        tapText("Exact amounts")
        compose.onNodeWithContentDescription("Amount for Maya Chen").performTextInput("50")
        letTypingSettle()
        compose.onNodeWithText("₹40.00 left to split").assertIsDisplayed()
        shoot("light-form-exact")
        tapText("Shares")
        tapIcon("More shares for Maya Chen")
        letTypingSettle()
        compose.onNodeWithText("₹60.00").assertIsDisplayed()
        compose.onNodeWithText("₹30.00").assertIsDisplayed()
        shoot("light-form-shares")

        tapText("By item")
        compose.onNodeWithText("Adds up from the items below").assertIsDisplayed()
        compose.onNode(hasSetTextAction() and hasText("Item 1")).performTextInput("Margherita")
        compose.onNode(hasSetTextAction() and hasText("Line total")).performTextInput("60")
        compose.onNode(hasSetTextAction() and hasText("Tip")).performTextInput("6")
        letTypingSettle()
        compose.onAllNodesWithText("₹33.00").assertCountEquals(2)
        shoot("light-form-items")

        tapText("Repeat")
        shoot("light-form-repeats")
        tapText("Save recurring bill")
        letTypingSettle()
        val saved = runBlocking { engine.listExpenses().getOrThrow() }.first { it.description == "Pizza night" }
        assertEquals(6_600L, saved.totalMinor)
        assertEquals(SplitMode.ITEMIZED, saved.splitMode)
        assertEquals(setOf(3_300L), saved.shares.map { it.owedMinor }.toSet())
        val rule = runBlocking { engine.listRecurring().getOrThrow() }.first { it.description == "Pizza night" }
        assertEquals(RecurrenceFrequency.MONTHLY, rule.frequency)
        assertTrue(rule.nextDueDate > LocalDate.now().toString())
    }

    @Test
    fun planningScreens() {
        launch()
        tapText("Account")
        tapText("Budgets")
        compose.onNodeWithText(monthTitle(YearMonth.now().toString())).assertExists()
        shoot("light-budgets")
        shootFormDialog("light-budget-new", compose.onNodeWithContentDescription("Add budget"))
        tapIcon("Back")
        tapText("Recurring bills")
        shoot("light-recurring")
        tapIcon("Options for Monthly Rent")
        tapText("Pause")
        compose.onNodeWithText("Paused").assertIsDisplayed()
        val rent = runBlocking { engine.listRecurring().getOrThrow() }.first { it.description == "Monthly Rent" }
        assertTrue(!rent.active)
    }

    @Test
    fun insightsAndSearch() {
        launch()
        tapIcon("Spending insights")
        shoot("light-insights")
        compose.onNode(hasContentDescription("November 2026", substring = true)).performClick()
        compose.onNodeWithText("November 2026").assertIsDisplayed()
        tapIcon("Back")
        tapIcon("Search expenses")
        shoot("light-search")
        tapIcon("Filters")
        shoot("light-search-filters")
    }

    @Test
    fun darkDetailScreens() {
        launch(ThemeMode.DARK)
        tapIcon("Spending insights")
        shoot("dark-insights")
        tapIcon("Back")
        tapText("Groups")
        tapText("Apartment 4B")
        shoot("dark-group")
        tapText("Settle up")
        shoot("dark-settle")
    }
}
