package com.splitwiseclone.ui.navigation

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.People
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.splitwiseclone.AppContainer
import com.splitwiseclone.ui.activity.ActivityFeedScreen
import com.splitwiseclone.ui.expenses.AddEditExpenseScreen
import com.splitwiseclone.ui.expenses.ExpenseDetailScreen
import com.splitwiseclone.ui.friends.FriendDetailScreen
import com.splitwiseclone.ui.friends.FriendsListScreen
import com.splitwiseclone.ui.groups.GroupDetailScreen
import com.splitwiseclone.ui.groups.GroupsListScreen
import com.splitwiseclone.ui.home.HomeScreen
import com.splitwiseclone.ui.insights.InsightsScreen
import com.splitwiseclone.ui.insights.SearchScreen
import com.splitwiseclone.ui.plan.BudgetsScreen
import com.splitwiseclone.ui.plan.RecurringScreen
import com.splitwiseclone.ui.settings.AccountSettingsScreen
import com.splitwiseclone.ui.settle.SettleUpScreen
import com.splitwiseclone.ui.share.JoinGroupScreen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/**
 * Type-safe Navigation Compose routes for the entire Splitwiser app.
 * Note: Navigation Compose 2.8.x default NavTypes do not allow nullable `Long?`,
 * so [SettleUp.amountMinor] uses `0L` as the unset sentinel.
 */
sealed interface SplitwiseRoute {
    @Serializable
    data object Home : SplitwiseRoute

    @Serializable
    data object Groups : SplitwiseRoute

    @Serializable
    data object Friends : SplitwiseRoute

    @Serializable
    data object Activity : SplitwiseRoute

    @Serializable
    data object Account : SplitwiseRoute

    @Serializable
    data object Budgets : SplitwiseRoute

    @Serializable
    data object Recurring : SplitwiseRoute

    @Serializable
    data class JoinGroup(val invitation: String? = null) : SplitwiseRoute

    @Serializable
    data class GroupDetail(val groupId: String) : SplitwiseRoute

    @Serializable
    data class FriendDetail(val friendId: String) : SplitwiseRoute

    @Serializable
    data class AddEditExpense(
        val expenseId: String? = null,
        val groupId: String? = null,
        val friendId: String? = null,
        val duplicateOf: String? = null,
        val quickText: String? = null,
        val recurring: Boolean = false,
    ) : SplitwiseRoute

    @Serializable
    data class ExpenseDetail(val expenseId: String) : SplitwiseRoute

    @Serializable
    data class SettleUp(
        val groupId: String? = null,
        val friendId: String? = null,
        val fromUserId: String? = null,
        val toUserId: String? = null,
        val amountMinor: Long = 0L,
        val currency: String? = null,
    ) : SplitwiseRoute

    @Serializable
    data class Insights(val groupId: String? = null) : SplitwiseRoute

    @Serializable
    data class Search(
        val groupId: String? = null,
        val friendId: String? = null,
    ) : SplitwiseRoute
}

private data class Tab(
    val route: SplitwiseRoute,
    val label: String,
    val icon: ImageVector,
    val offersAddExpense: Boolean = true,
)

private val tabs = listOf(
    Tab(SplitwiseRoute.Home, "Home", Icons.Default.Home),
    Tab(SplitwiseRoute.Groups, "Groups", Icons.Default.Groups),
    Tab(SplitwiseRoute.Friends, "Friends", Icons.Default.People),
    Tab(SplitwiseRoute.Activity, "Activity", Icons.Default.History, offersAddExpense = false),
    Tab(SplitwiseRoute.Account, "Account", Icons.Default.AccountCircle, offersAddExpense = false),
)

/** From this width up, tabs move to the side and content stops stretching. */
private const val WIDE_LAYOUT_DP = 600

private fun NavHostController.openTab(route: SplitwiseRoute) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
fun SplitwiseNavHost(
    container: AppContainer,
    modifier: Modifier = Modifier,
    /** An invitation link that opened the app. */
    invitation: String? = null,
    onInvitationOpened: () -> Unit = {},
) {
    val navController = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val destination = backStackEntry?.destination
    var refreshVersion by rememberSaveable { mutableIntStateOf(0) }
    val notifyDataChanged = {
        refreshVersion += 1
        container.sync.notifyEdited()
    }

    // Shared groups stay in step while the app is on screen. MainActivity schedules the rest.
    LaunchedEffect(container) { container.sync.incoming.collect { refreshVersion += 1 } }
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(container, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) { container.sync.run() }
    }

    LaunchedEffect(invitation) {
        if (invitation != null) {
            // When the link is what started the app, Home has to be there first.
            navController.currentBackStackEntryFlow.first()
            navController.navigate(SplitwiseRoute.JoinGroup(invitation))
            onInvitationOpened()
        }
    }

    val currentTab = tabs.firstOrNull { destination?.hasRoute(it.route::class) == true }
    val isWide = LocalConfiguration.current.screenWidthDp >= WIDE_LAYOUT_DP

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (currentTab != null && !isWide) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                    tabs.forEach { tab ->
                        NavigationBarItem(
                            selected = tab == currentTab,
                            onClick = { navController.openTab(tab.route) },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { TabLabel(tab.label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.onPrimary,
                                indicatorColor = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    }
                }
            }
        },
        floatingActionButton = {
            if (currentTab?.offersAddExpense == true) {
                ExtendedFloatingActionButton(
                    onClick = { navController.navigate(SplitwiseRoute.AddEditExpense()) },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    icon = { Icon(Icons.Default.Add, contentDescription = "Add expense") },
                    text = { Text("Add expense") },
                )
            }
        },
    ) { innerPadding ->
        Row(Modifier.fillMaxSize().padding(innerPadding)) {
            if (currentTab != null && isWide) {
                NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                    tabs.forEach { tab ->
                        NavigationRailItem(
                            selected = tab == currentTab,
                            onClick = { navController.openTab(tab.route) },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { TabLabel(tab.label) },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.onPrimary,
                                indicatorColor = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    }
                }
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.TopCenter) {
                AppRoutes(
                    navController = navController,
                    container = container,
                    refreshVersion = refreshVersion,
                    notifyDataChanged = notifyDataChanged,
                    onMessage = { message, onView ->
                        scope.launch {
                            snackbar.currentSnackbarData?.dismiss()
                            val answer = snackbar.showSnackbar(message, "View".takeIf { onView != null }, duration = SnackbarDuration.Short)
                            if (answer == SnackbarResult.ActionPerformed) onView?.invoke()
                        }
                    },
                    modifier = Modifier.widthIn(max = 720.dp).fillMaxSize(),
                )
            }
        }
    }
}

/** Five labels share the width, so they stop growing before they would be cut off. */
@Composable
private fun TabLabel(text: String) {
    val density = LocalDensity.current
    val capped = Density(density.density, density.fontScale.coerceAtMost(1.15f))
    CompositionLocalProvider(LocalDensity provides capped) { Text(text, maxLines = 1) }
}

@Composable
private fun AppRoutes(
    navController: NavHostController,
    container: AppContainer,
    refreshVersion: Int,
    notifyDataChanged: () -> Unit,
    /** Says what happened at the bottom of whatever screen is showing; [onView] adds a View button. */
    onMessage: (message: String, onView: (() -> Unit)?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val back: () -> Unit = { navController.popBackStack() }
    val openExpense = { id: String -> navController.navigate(SplitwiseRoute.ExpenseDetail(id)) }
    val openGroup = { id: String -> navController.navigate(SplitwiseRoute.GroupDetail(id)) }
    val openFriend = { id: String -> navController.navigate(SplitwiseRoute.FriendDetail(id)) }
    val openSearch = { navController.navigate(SplitwiseRoute.Search()) }
    val openInsights = { navController.navigate(SplitwiseRoute.Insights()) }

    NavHost(
        navController = navController,
        startDestination = SplitwiseRoute.Home,
        modifier = modifier,
        enterTransition = { fadeIn() },
        exitTransition = { fadeOut() },
    ) {
        composable<SplitwiseRoute.Home> {
            HomeScreen(
                container = container,
                refreshVersion = refreshVersion,
                onQuickAdd = { text -> navController.navigate(SplitwiseRoute.AddEditExpense(quickText = text)) },
                onOpenFriend = openFriend,
                onOpenFriends = { navController.openTab(SplitwiseRoute.Friends) },
                onOpenGroups = { navController.openTab(SplitwiseRoute.Groups) },
                onJoinGroup = { navController.navigate(SplitwiseRoute.JoinGroup()) },
                onOpenExpense = openExpense,
                onOpenActivity = { navController.openTab(SplitwiseRoute.Activity) },
                onOpenBudgets = { navController.navigate(SplitwiseRoute.Budgets) },
                onOpenRecurring = { navController.navigate(SplitwiseRoute.Recurring) },
                onOpenInsights = openInsights,
                onOpenSearch = openSearch,
                onDataChanged = notifyDataChanged,
            )
        }

        composable<SplitwiseRoute.Groups> {
            GroupsListScreen(
                container = container,
                refreshVersion = refreshVersion,
                onOpenGroup = openGroup,
                onJoinGroup = { navController.navigate(SplitwiseRoute.JoinGroup()) },
                onOpenSearch = openSearch,
                onDataChanged = notifyDataChanged,
            )
        }

        composable<SplitwiseRoute.JoinGroup> { entry ->
            JoinGroupScreen(
                container = container,
                invitation = entry.toRoute<SplitwiseRoute.JoinGroup>().invitation,
                onNavigateBack = back,
                onOpenGroup = { groupId ->
                    navController.navigate(SplitwiseRoute.GroupDetail(groupId)) {
                        popUpTo<SplitwiseRoute.JoinGroup> { inclusive = true }
                    }
                },
                onDataChanged = notifyDataChanged,
            )
        }

        composable<SplitwiseRoute.Friends> {
            FriendsListScreen(
                container = container,
                refreshVersion = refreshVersion,
                onOpenFriend = openFriend,
                onDataChanged = notifyDataChanged,
            )
        }

        composable<SplitwiseRoute.Activity> {
            ActivityFeedScreen(
                container = container,
                onOpenExpense = openExpense,
                onOpenGroup = openGroup,
                refreshVersion = refreshVersion,
                onDataChanged = notifyDataChanged,
            )
        }

        composable<SplitwiseRoute.Account> {
            AccountSettingsScreen(
                container = container,
                onOpenInsights = openInsights,
                onOpenBudgets = { navController.navigate(SplitwiseRoute.Budgets) },
                onOpenRecurring = { navController.navigate(SplitwiseRoute.Recurring) },
                onDataChanged = notifyDataChanged,
            )
        }

        composable<SplitwiseRoute.Budgets> {
            BudgetsScreen(container = container, onNavigateBack = back, onDataChanged = notifyDataChanged)
        }

        composable<SplitwiseRoute.Recurring> {
            RecurringScreen(
                container = container,
                refreshVersion = refreshVersion,
                onNavigateBack = back,
                onAddRecurring = { navController.navigate(SplitwiseRoute.AddEditExpense(recurring = true)) },
                onDataChanged = notifyDataChanged,
            )
        }

        composable<SplitwiseRoute.GroupDetail> { entry ->
            GroupDetailScreen(
                container = container,
                groupId = entry.toRoute<SplitwiseRoute.GroupDetail>().groupId,
                refreshVersion = refreshVersion,
                onNavigateBack = back,
                onAddExpense = { groupId ->
                    navController.navigate(SplitwiseRoute.AddEditExpense(groupId = groupId))
                },
                onOpenExpense = openExpense,
                onSettleUp = { groupId, fromUserId, toUserId, amountMinor, currency ->
                    navController.navigate(
                        SplitwiseRoute.SettleUp(
                            groupId = groupId,
                            fromUserId = fromUserId,
                            toUserId = toUserId,
                            amountMinor = amountMinor ?: 0L,
                            currency = currency,
                        ),
                    )
                },
                onOpenInsights = { groupId ->
                    navController.navigate(SplitwiseRoute.Insights(groupId = groupId))
                },
                onOpenSearch = { groupId ->
                    navController.navigate(SplitwiseRoute.Search(groupId = groupId))
                },
                onDataChanged = notifyDataChanged,
            )
        }

        composable<SplitwiseRoute.FriendDetail> { entry ->
            FriendDetailScreen(
                container = container,
                friendId = entry.toRoute<SplitwiseRoute.FriendDetail>().friendId,
                refreshVersion = refreshVersion,
                onNavigateBack = back,
                onAddExpense = { friendId ->
                    navController.navigate(SplitwiseRoute.AddEditExpense(friendId = friendId))
                },
                onOpenExpense = openExpense,
                onOpenGroup = openGroup,
                onSettleUp = { friendId ->
                    navController.navigate(SplitwiseRoute.SettleUp(friendId = friendId))
                },
                onOpenSearch = { friendId ->
                    navController.navigate(SplitwiseRoute.Search(friendId = friendId))
                },
                onDataChanged = notifyDataChanged,
            )
        }

        composable<SplitwiseRoute.AddEditExpense> { entry ->
            val route = entry.toRoute<SplitwiseRoute.AddEditExpense>()
            AddEditExpenseScreen(
                container = container,
                expenseId = route.expenseId,
                initialGroupId = route.groupId,
                initialFriendId = route.friendId,
                duplicateOf = route.duplicateOf,
                quickText = route.quickText,
                startRecurring = route.recurring,
                onNavigateBack = back,
                onSaved = { savedId, message ->
                    notifyDataChanged()
                    back()
                    onMessage(message, savedId?.let { id -> { openExpense(id) } })
                },
            )
        }

        composable<SplitwiseRoute.ExpenseDetail> { entry ->
            ExpenseDetailScreen(
                container = container,
                expenseId = entry.toRoute<SplitwiseRoute.ExpenseDetail>().expenseId,
                refreshVersion = refreshVersion,
                onNavigateBack = back,
                onEditExpense = { expenseId ->
                    navController.navigate(SplitwiseRoute.AddEditExpense(expenseId = expenseId))
                },
                onDuplicateExpense = { expenseId ->
                    navController.navigate(SplitwiseRoute.AddEditExpense(duplicateOf = expenseId))
                },
                onOpenGroup = openGroup,
                onDataChanged = notifyDataChanged,
            )
        }

        composable<SplitwiseRoute.SettleUp> { entry ->
            val route = entry.toRoute<SplitwiseRoute.SettleUp>()
            SettleUpScreen(
                container = container,
                groupId = route.groupId,
                friendId = route.friendId,
                initialFromUserId = route.fromUserId,
                initialToUserId = route.toUserId,
                initialAmountMinor = route.amountMinor.takeIf { it > 0L },
                initialCurrency = route.currency,
                onNavigateBack = back,
                onDataChanged = notifyDataChanged,
            )
        }

        composable<SplitwiseRoute.Insights> { entry ->
            InsightsScreen(
                container = container,
                initialGroupId = entry.toRoute<SplitwiseRoute.Insights>().groupId,
                onNavigateBack = back,
                refreshVersion = refreshVersion,
            )
        }

        composable<SplitwiseRoute.Search> { entry ->
            val route = entry.toRoute<SplitwiseRoute.Search>()
            SearchScreen(
                container = container,
                initialGroupId = route.groupId,
                initialFriendId = route.friendId,
                onOpenExpense = openExpense,
                onNavigateBack = back,
            )
        }
    }
}
