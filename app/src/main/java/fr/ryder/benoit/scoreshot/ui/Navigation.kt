package fr.ryder.benoit.scoreshot.ui

import android.graphics.Bitmap
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSerializable
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.runtime.serialization.NavKeySerializer
import androidx.savedstate.compose.serialization.serializers.MutableStateSerializer
import fr.ryder.benoit.scoreshot.TAG
import kotlinx.serialization.Serializable
import kotlinx.serialization.serializer


@Serializable
sealed interface AppRoute : NavKey {
    /// True if route must not be kept in the stack; it will be removed as soon has screen is left
    val isTransient: Boolean get() = false
}

@Composable
fun rememberAppNavBackStack(vararg elements: AppRoute): NavBackStack<AppRoute> {
    return rememberSerializable(serializer = serializer()) {
        NavBackStack(*elements)
    }
}


@Composable
fun rememberNavigator(
    startRoute: AppRoute,
    topLevelRoutes: Set<AppRoute>,
): Navigator {
    val topLevelRoute = rememberSerializable(
        startRoute,
        serializer = MutableStateSerializer(NavKeySerializer()),
    ) {
        mutableStateOf(startRoute)
    }

    val backStacks = topLevelRoutes.associateWith { key -> rememberAppNavBackStack(key) }
    return remember(startRoute, topLevelRoute, backStacks) {
        Navigator(
            startRoute = startRoute,
            topLevelRoute = topLevelRoute,
            backStacks = backStacks,
        )
    }
}

@VisibleForTesting
fun testNavigator(
    startRoute: AppRoute,
    topLevelRoutes: Set<AppRoute>,
): Navigator = Navigator(
  startRoute = HomeRoute,
  topLevelRoute = mutableStateOf(startRoute),
  backStacks = topLevelRoutes.associateWith { key -> NavBackStack(key) }
)


/**
 * Retain navigation state, provide methods to navigate
 *
 * Each top level route has it own (sub)stack.
 * Going back from a top level route goes back to the start route.
 */
class Navigator(
    val startRoute: AppRoute,
    topLevelRoute: MutableState<AppRoute>,
    val backStacks: Map<AppRoute, NavBackStack<AppRoute>>,
) {
    var topLevelRoute: AppRoute by topLevelRoute

    fun navigate(route: AppRoute) {
        Log.i(TAG, "Navigator: navigate to ${route}")
        val currentStack = backStacks[topLevelRoute] ?: error("Top level stack not found for ${topLevelRoute}")
        if (currentStack.lastOrNull()?.isTransient == true) {
            currentStack.removeLastOrNull()
        }
        if (route in backStacks) {
            topLevelRoute = route
        } else {
            backStacks[topLevelRoute]?.add(route)
        }
    }

    fun goBack() {
        // Stacks are initialized with their top level route as first element
        // This is not needed right now, but would be used if we decide to merge stacks
        val currentStack = backStacks[topLevelRoute] ?: error("Top level stack not found for ${topLevelRoute}")
        if (currentStack.last() == topLevelRoute) {
            // Back from a top level route: back to start route
            topLevelRoute = startRoute
            Log.i(TAG, "Navigator: back to start route")
        } else {
            currentStack.removeLastOrNull()
            Log.i(TAG, "Navigator: back to ${currentStack.lastOrNull()}")
        }
    }

    fun currentRoute(): AppRoute {
        val currentStack = backStacks[topLevelRoute] ?: error("Top level stack not found for ${topLevelRoute}")
        return if (currentStack.isEmpty()) {
            topLevelRoute
        } else {
            currentStack.last()
        }
    }

    @Composable
    fun toEntries(entryProvider: (AppRoute) -> NavEntry<AppRoute>): List<NavEntry<AppRoute>> {
        // Note: remembering all routes, even those not in use, is required to correctly retain their state
        val decoratedEntries = backStacks.mapValues { (_, stack) ->
            val decorators = listOf(
                rememberSaveableStateHolderNavEntryDecorator<AppRoute>(),
                rememberViewModelStoreNavEntryDecorator(),
            )
            rememberDecoratedNavEntries(
                backStack = stack,
                entryDecorators = decorators,
                entryProvider = entryProvider
            )
        }

        // Return backstacks for routes in use
        val topLevelRoutesInUse = if (topLevelRoute == startRoute) {
            listOf(startRoute)
        } else {
            listOf(startRoute, topLevelRoute)
        }

        return topLevelRoutesInUse.flatMap {
            decoratedEntries[it] ?: error("Top level stack not found for ${it}")
        }
    }
}

