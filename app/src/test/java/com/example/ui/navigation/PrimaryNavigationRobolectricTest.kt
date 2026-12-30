package com.example.ui.navigation

import android.app.Application
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.navigation.NavHostController
import androidx.navigation.createGraph
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.compose.composable
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class PrimaryNavigationRobolectricTest {
    private lateinit var controller: NavHostController
    private lateinit var navigator: ComposeNavigator
    private lateinit var store: ViewModelStore

    @Before
    fun setup() {
        store = ViewModelStore()
        val owner = object : LifecycleOwner {
            private val registry = LifecycleRegistry(this)
            override val lifecycle: Lifecycle get() = registry
            init { registry.currentState = Lifecycle.State.RESUMED }
        }
        navigator = ComposeNavigator()
        controller = NavHostController(ApplicationProvider.getApplicationContext()).apply {
            setLifecycleOwner(owner)
            setViewModelStore(store)
            navigatorProvider.addNavigator(navigator)
            graph = createGraph(startDestination = HOME_ROUTE) {
                PRIMARY_TAB_ROOTS.forEach { route -> composable(route) {} }
                composable("obligatory_prayers") {}
            }
        }
        completeTransitions()
    }

    @After
    fun teardown() {
        store.clear()
    }

    private fun completeTransitions() {
        // NavHost normally marks these complete when the animations finish.
        (navigator.backStack.value + controller.visibleEntries.value)
            .distinct()
            .filter { it.destination.navigatorName == "composable" }
            .forEach { navigator.onTransitionComplete(it) }
    }

    private fun switchTo(target: String) {
        controller.navigatePrimaryTab(target)
        completeTransitions()
    }

    private fun routes() = navigator.backStack.value.map { it.destination.route }

    @Test
    fun repeatedTabChangesKeepOnlyHomeAndTheActiveTab() {
        repeat(30) {
            for (target in PRIMARY_TAB_ROOTS.filterNot { it == HOME_ROUTE }) {
                switchTo(target)
                assertEquals(listOf(HOME_ROUTE, target), routes())
                val entryId = controller.currentBackStackEntry!!.id
                switchTo(target)
                assertEquals(entryId, controller.currentBackStackEntry!!.id)
                assertEquals(listOf(HOME_ROUTE, target), routes())
            }
            switchTo(HOME_ROUTE)
            assertEquals(listOf(HOME_ROUTE), routes())
        }
        switchTo("notes")
        assertTrue(controller.popBackStack())
        completeTransitions()
        assertEquals(listOf(HOME_ROUTE), routes())
        assertNull(controller.previousBackStackEntry)
    }

    @Test
    fun switchingTabsRestoresSavedEntryAndNestedBackStillWorks() {
        switchTo("tasks")
        val entry = controller.currentBackStackEntry!!
        entry.savedStateHandle["test"] = "retained"
        switchTo("notes")
        switchTo("tasks")
        assertEquals(entry.id, controller.currentBackStackEntry!!.id)
        assertEquals("retained", controller.currentBackStackEntry!!.savedStateHandle.get<String>("test"))

        switchTo("prayer_hub")
        controller.navigate("obligatory_prayers")
        completeTransitions()
        assertEquals(listOf(HOME_ROUTE, "prayer_hub", "obligatory_prayers"), routes())
        switchTo("notes")
        switchTo("prayer_hub")
        assertEquals(listOf(HOME_ROUTE, "prayer_hub", "obligatory_prayers"), routes())

        // Re-selecting the current subsection's tab returns to the tab root.
        switchTo("prayer_hub")
        assertEquals(listOf(HOME_ROUTE, "prayer_hub"), routes())
        controller.navigate("obligatory_prayers")
        completeTransitions()
        assertTrue(controller.popBackStack())
        completeTransitions()
        assertEquals(listOf(HOME_ROUTE, "prayer_hub"), routes())
        switchTo(HOME_ROUTE)
        assertEquals(listOf(HOME_ROUTE), routes())
    }
}
