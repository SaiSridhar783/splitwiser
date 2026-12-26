package com.splitwiseclone.ui.navigation

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.People
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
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
import com.splitwiseclone.ui.insights.InsightsScreen
import com.splitwiseclone.ui.insights.SearchScreen
import com.splitwiseclone.ui.settle.SettleUpScreen
import com.splitwiseclone.ui.settings.AccountSettingsScreen
import kotlinx.serialization.Serializable

/**
 * Type-safe Navigation Compose routes for the entire Splitwiser app.
 * Note: Navigation Compose 2.8.x default NavTypes do not allow nullable `Long?`,
 * so [SettleUp.amountMinor] uses `0L` as the unset sentinel.
 */
sealed interface SplitwiseRoute {
    @Serializable
    data object Groups : SplitwiseRoute

    @Serializable
    data object Friends : SplitwiseRoute

    @Serializable
    data object Activity : SplitwiseRoute

    @Serializable
    data object Account : SplitwiseRoute

    @Serializable
    data class GroupDetail(val groupId: String) : SplitwiseRoute

    @Serializable
    data class FriendDetail(val friendId: String) : SplitwiseRoute

    @Serializable
    data class AddEditExpense(
        val expenseId: String? = null,
        val groupId: String? = null,
        val friendId: String? = null,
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

private data class TopLevelDestination(
    val route: SplitwiseRoute,
    val label: String,
    val icon: ImageVector,
    val contentDescription: String,
)

private val topLevelDestinations = listOf(
    TopLevelDestination(
        route = SplitwiseRoute.Groups,
        label = "Groups",
        icon = Icons.Default.Groups,
        contentDescription = "Groups tab",
    ),
    TopLevelDestination(
        route = SplitwiseRoute.Friends,
        label = "Friends",
        icon = Icons.Default.People,
        contentDescription = "Friends tab",
    ),
    TopLevelDestination(
        route = SplitwiseRoute.Activity,
        label = "Activity",
        icon = Icons.Default.History,
        contentDescription = "Activity tab",
    ),
    TopLevelDestination(
        route = SplitwiseRoute.Account,
        label = "Account",
        icon = Icons.Default.AccountCircle,
        contentDescription = "Account tab",
    ),
)

@Composable
fun SplitwiseNavHost(
    container: AppContainer,
    modifier: Modifier = Modifier,
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    var refreshVersion by rememberSaveable { mutableIntStateOf(0) }
    val notifyDataChanged = { refreshVersion += 1 }

    val showBottomBar = topLevelDestinations.any { dest ->
        currentDestination?.hasRoute(dest.route::class) == true
    }
    val showGlobalFab = currentDestination?.hasRoute(SplitwiseRoute.Groups::class) == true ||
        currentDestination?.hasRoute(SplitwiseRoute.Friends::class) == true ||
        currentDestination?.hasRoute(SplitwiseRoute.Activity::class) == true

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    topLevelDestinations.forEach { dest ->
                        val selected = currentDestination?.hasRoute(dest.route::class) == true
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(dest.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                Icon(
                                    imageVector = dest.icon,
                                    contentDescription = dest.contentDescription,
                                )
                            },
                            label = { Text(dest.label, maxLines = 1) },
                        )
                    }
                }
            }
        },
        floatingActionButton = {
            if (showGlobalFab) {
                ExtendedFloatingActionButton(
                    onClick = { navController.navigate(SplitwiseRoute.AddEditExpense()) },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    icon = {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Add expense",
                        )
                    },
                    text = { Text("Add expense") },
                    modifier = Modifier.semantics { contentDescription = "Add new expense" },
                )
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = SplitwiseRoute.Groups,
            modifier = Modifier.padding(innerPadding),
        ) {
            composable<SplitwiseRoute.Groups> {
                GroupsListScreen(
                    container = container,
                    refreshVersion = refreshVersion,
                    onOpenGroup = { groupId ->
                        navController.navigate(SplitwiseRoute.GroupDetail(groupId))
                    },
                    onOpenSearch = {
                        navController.navigate(SplitwiseRoute.Search())
                    },
                    onOpenInsights = {
                        navController.navigate(SplitwiseRoute.Insights())
                    },
                    onDataChanged = notifyDataChanged,
                )
            }

            composable<SplitwiseRoute.Friends> {
                FriendsListScreen(
                    container = container,
                    refreshVersion = refreshVersion,
                    onOpenFriend = { friendId ->
                        navController.navigate(SplitwiseRoute.FriendDetail(friendId))
                    },
                    onOpenSearch = {
                        navController.navigate(SplitwiseRoute.Search())
                    },
                    onOpenInsights = {
                        navController.navigate(SplitwiseRoute.Insights())
                    },
                    onDataChanged = notifyDataChanged,
                )
            }

            composable<SplitwiseRoute.Activity> {
                ActivityFeedScreen(
                    container = container,
                    onOpenExpense = { expenseId ->
                        navController.navigate(SplitwiseRoute.ExpenseDetail(expenseId))
                    },
                    onOpenGroup = { groupId ->
                        navController.navigate(SplitwiseRoute.GroupDetail(groupId))
                    },
                    onOpenSearch = {
                        navController.navigate(SplitwiseRoute.Search())
                    },
                    refreshVersion = refreshVersion,
                    onDataChanged = notifyDataChanged,
                )
            }

            composable<SplitwiseRoute.Account> {
                AccountSettingsScreen(
                    container = container,
                    onOpenInsights = {
                        navController.navigate(SplitwiseRoute.Insights())
                    },
                    onOpenSearch = {
                        navController.navigate(SplitwiseRoute.Search())
                    },
                    onDataChanged = notifyDataChanged,
                )
            }

            composable<SplitwiseRoute.GroupDetail> { entry ->
                val route = entry.toRoute<SplitwiseRoute.GroupDetail>()
                GroupDetailScreen(
                    container = container,
                    groupId = route.groupId,
                    refreshVersion = refreshVersion,
                    onNavigateBack = { navController.popBackStack() },
                    onAddExpense = { groupId ->
                        navController.navigate(SplitwiseRoute.AddEditExpense(groupId = groupId))
                    },
                    onOpenExpense = { expenseId ->
                        navController.navigate(SplitwiseRoute.ExpenseDetail(expenseId))
                    },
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
                val route = entry.toRoute<SplitwiseRoute.FriendDetail>()
                FriendDetailScreen(
                    container = container,
                    friendId = route.friendId,
                    refreshVersion = refreshVersion,
                    onNavigateBack = { navController.popBackStack() },
                    onAddExpense = { friendId ->
                        navController.navigate(SplitwiseRoute.AddEditExpense(friendId = friendId))
                    },
                    onOpenExpense = { expenseId ->
                        navController.navigate(SplitwiseRoute.ExpenseDetail(expenseId))
                    },
                    onOpenGroup = { groupId ->
                        navController.navigate(SplitwiseRoute.GroupDetail(groupId))
                    },
                    onSettleUp = { friendId, fromUserId, toUserId, amountMinor, currency ->
                        navController.navigate(
                            SplitwiseRoute.SettleUp(
                                friendId = friendId,
                                fromUserId = fromUserId,
                                toUserId = toUserId,
                                amountMinor = amountMinor ?: 0L,
                                currency = currency,
                            ),
                        )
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
                    onNavigateBack = { navController.popBackStack() },
                    onSaved = { savedExpenseId ->
                        notifyDataChanged()
                        if (route.expenseId != null || savedExpenseId == null) {
                            navController.popBackStack()
                        } else {
                            navController.navigate(SplitwiseRoute.ExpenseDetail(savedExpenseId)) {
                                popUpTo<SplitwiseRoute.AddEditExpense> { inclusive = true }
                            }
                        }
                    },
                )
            }

            composable<SplitwiseRoute.ExpenseDetail> { entry ->
                val route = entry.toRoute<SplitwiseRoute.ExpenseDetail>()
                ExpenseDetailScreen(
                    container = container,
                    expenseId = route.expenseId,
                    refreshVersion = refreshVersion,
                    onNavigateBack = { navController.popBackStack() },
                    onEditExpense = { expenseId ->
                        navController.navigate(SplitwiseRoute.AddEditExpense(expenseId = expenseId))
                    },
                    onOpenGroup = { groupId ->
                        navController.navigate(SplitwiseRoute.GroupDetail(groupId))
                    },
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
                    onNavigateBack = { navController.popBackStack() },
                    onSettled = {
                        notifyDataChanged()
                        navController.popBackStack()
                    },
                )
            }

            composable<SplitwiseRoute.Insights> { entry ->
                val route = entry.toRoute<SplitwiseRoute.Insights>()
                InsightsScreen(
                    container = container,
                    initialGroupId = route.groupId,
                    onNavigateBack = { navController.popBackStack() },
                    refreshVersion = refreshVersion,
                )
            }

            composable<SplitwiseRoute.Search> { entry ->
                val route = entry.toRoute<SplitwiseRoute.Search>()
                SearchScreen(
                    container = container,
                    initialGroupId = route.groupId,
                    initialFriendId = route.friendId,
                    onOpenExpense = { expenseId ->
                        navController.navigate(SplitwiseRoute.ExpenseDetail(expenseId))
                    },
                    onNavigateBack = { navController.popBackStack() },
                )
            }
        }
    }
}
