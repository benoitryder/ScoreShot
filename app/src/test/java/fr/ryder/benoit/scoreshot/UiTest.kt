package fr.ryder.benoit.scoreshot

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import fr.ryder.benoit.scoreshot.ui.AppRoute
import fr.ryder.benoit.scoreshot.ui.EditScoreRoute
import fr.ryder.benoit.scoreshot.ui.HomeRoute
import fr.ryder.benoit.scoreshot.ui.MainContent
import fr.ryder.benoit.scoreshot.ui.Navigator
import fr.ryder.benoit.scoreshot.ui.ScoreListRoute
import fr.ryder.benoit.scoreshot.ui.SettingsRoute
import fr.ryder.benoit.scoreshot.ui.testMainNavigator
import junit.framework.TestCase.assertEquals
import junit.framework.TestCase.assertNotNull
import junit.framework.TestCase.assertNull
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import kotlin.time.Clock
import kotlin.time.Instant


@AndroidEntryPoint
class HiltTestActivity : ComponentActivity()


@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class UiTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<HiltTestActivity>()

    private lateinit var database: ScoreDatabase
    private lateinit var dao: ScoreDao

    private val defaultGames: List<Game> = listOf(
        Game(
            id = "dummy",
            fullName = "Dummy Game",
            shortName = "DMY",
            props = mapOf(
                "magic" to GameProp("Magic", "int", true),
            ),
            details = listOf("magic"),
            screens = listOf("dummy.screen"),
        ),
    )

    private val defaultScreens: List<GameScreen> = listOf(
        GameScreen(
            id = "dummy.screen",
            name = "Dummy Screen",
            gameId = "dummy",
            featuresId = "dummy",
            playerCount = 1,
            props = mapOf(
                "level" to GameProp("Level", "int", true),
                "name" to GameProp("Name", "str", true),
            ),
            elements = listOf(),
        ),
    )

    fun navigateAndBack(navigator: Navigator, route: AppRoute) {
        composeRule.runOnIdle { navigator.navigate(route) }
        composeRule.waitForIdle()
        composeRule.runOnIdle { navigator.goBack() }
        composeRule.waitForIdle()
    }

    @Before
    fun init() {
        hiltRule.inject()
    }

    @Before
    fun setup() {
        ShadowLog.stream = System.out
        val context = ApplicationProvider.getApplicationContext<Context>()
        GameManager.testSetup(context, defaultGames, defaultScreens)
        val db = ScoreManager.testSetup(context)
        dao = db.dao
    }

    @After
    fun teardown() {
        ScoreManager.testTeardown()
        GameManager.testTeardown()
    }

    @Test
    fun testScoreList_selection() {
        val ids = runBlocking {
            listOf(
                dao.insertScore(dummyScore(stage = "STAGE 0")),
                dao.insertScore(dummyScore(stage = "STAGE 1")),
                dao.insertScore(dummyScore(stage = "STAGE 2", validated = false)),
                dao.insertScore(dummyScore(stage = "STAGE 3", validated = false)),
            )
        }

        val navigator = testMainNavigator()
        navigator.navigate(ScoreListRoute)

        composeRule.setContent {
            MainContent(navigator = navigator)
        }

        val topBarDelete = composeRule.onNode(hasContentDescription("Delete") and hasAnyAncestor(hasTestTag("TopAppBar")))

        // Get list items
        val items = (1..ids.size).map {
            composeRule.onNodeWithText("STAGE ${it - 1}")
        }

        // Initial checks
        items.forEach { it.assertIsDisplayed() }
        topBarDelete.assertIsNotDisplayed()
        //XXX Use a semantics to check selected items

        // Select one item
        items[1].performTouchInput { longClick() }
        // Selection is active, delete icon is present
        topBarDelete.assertIsDisplayed()

        // Select another item, with a normal click
        items[3].performClick()
        topBarDelete.assertIsDisplayed()

        // Unselect first item
        items[1].performClick()
        topBarDelete.assertIsDisplayed()

        // Unselect second item, selection is over
        items[3].performClick()
        topBarDelete.assertIsNotDisplayed()
    }

    @Test
    fun testScoreList_selectionDeletion() {
        // Insert some scores
        val ids = runBlocking {
            listOf(
                dao.insertScore(dummyScore(stage = "STAGE 0")),
                dao.insertScore(dummyScore(stage = "STAGE 1", validated = false)),
                dao.insertScore(dummyScore(stage = "STAGE 2", validated = false)),
                dao.insertScore(dummyScore(stage = "STAGE 3")),
                dao.insertScore(dummyScore(stage = "STAGE 4")),
            )
        }

        val navigator = testMainNavigator()
        navigator.navigate(ScoreListRoute)

        composeRule.setContent {
            MainContent(navigator = navigator)
        }

        val topBarDelete = composeRule.onNode(hasContentDescription("Delete") and hasAnyAncestor(hasTestTag("TopAppBar")))
        val confirmDeletion = composeRule.onNode(hasText("Delete") and hasAnyAncestor(isDialog()))
        val cancelDeletion = composeRule.onNode(hasText("Cancel") and hasAnyAncestor(isDialog()))

        // Get list items
        val items = (1..ids.size).map {
            composeRule.onNodeWithText("STAGE ${it - 1}")
        }

        // Initial checks
        items.forEach { it.assertIsDisplayed() }
        topBarDelete.assertIsNotDisplayed()

        // Select one item
        items[1].performTouchInput { longClick() }
        // Click on "delete", but cancel the deletion
        topBarDelete.performClick()
        cancelDeletion.performClick()
        runBlocking { assertNotNull(dao.getScore(ids[1])) }

        // Select another item
        items[3].performClick()
        // Delete both items
        topBarDelete.performClick()
        confirmDeletion.performClick()
        // Screen has been refreshed
        items[0].assertIsDisplayed()
        items[1].assertIsNotDisplayed()
        items[2].assertIsDisplayed()
        items[3].assertIsNotDisplayed()
        items[4].assertIsDisplayed()
        // Check deletion
        runBlocking {
            assertNotNull(dao.getScore(ids[0]))
            assertNull(dao.getScore(ids[1]))
            assertNotNull(dao.getScore(ids[2]))
            assertNull(dao.getScore(ids[3]))
            assertNotNull(dao.getScore(ids[4]))
        }

        // Delete a single item
        items[4].performTouchInput { longClick() }
        topBarDelete.performClick()
        confirmDeletion.performClick()
        // Screen has been refreshed
        items[0].assertIsDisplayed()
        items[1].assertIsNotDisplayed()
        items[2].assertIsDisplayed()
        items[3].assertIsNotDisplayed()
        items[4].assertIsNotDisplayed()
        // Check deletion
        runBlocking {
            assertNotNull(dao.getScore(ids[0]))
            assertNull(dao.getScore(ids[1]))
            assertNotNull(dao.getScore(ids[2]))
            assertNull(dao.getScore(ids[3]))
            assertNull(dao.getScore(ids[4]))
        }
    }

    @Test
    fun testScoreList_selectionEdit() {
        // Insert some scores
        val itemIds = runBlocking {
            listOf(
                dao.insertScore(dummyScore(stage = "STAGE 0")),
                dao.insertScore(dummyScore(stage = "STAGE 1", validated = false)),
                dao.insertScore(dummyScore(stage = "STAGE 2", validated = false)),
                dao.insertScore(dummyScore(stage = "STAGE 3")),
                dao.insertScore(dummyScore(stage = "STAGE 4")),
            )
        }

        val navigator = testMainNavigator()
        navigator.navigate(ScoreListRoute)

        composeRule.setContent {
            MainContent(navigator = navigator)
        }

        val editScreenNext = composeRule.onNode(hasContentDescription("Fill later") or hasContentDescription("Confirm"))

        // Get list items
        val itemMatchers = (1..itemIds.size).map { hasText("STAGE ${it - 1}") }
        val itemNodes = itemMatchers.map { composeRule.onNode(it) }

        // Initial checks
        itemNodes.forEach { it.assertIsDisplayed() }

        // Select three item
        itemNodes[4].performTouchInput { longClick() }
        itemNodes[2].performClick()
        itemNodes[1].performClick()
        // Edit them by clicking on one of the "Edit" buttons
        composeRule.onNode(hasContentDescription("Edit") and hasAnyAncestor(itemMatchers[2])).performClick()

        // Check that we go through the 3 screens, in click order
        assertEquals(EditScoreRoute(itemIds[4]), navigator.currentRoute())
        editScreenNext.performClick()
        assertEquals(EditScoreRoute(itemIds[2]), navigator.currentRoute())
        editScreenNext.performClick()
        assertEquals(EditScoreRoute(itemIds[1]), navigator.currentRoute())
        editScreenNext.performClick()
        // Back to score list
        assertEquals(ScoreListRoute, navigator.currentRoute())

        // Select two items
        itemNodes[1].performTouchInput { longClick() }
        itemNodes[3].performClick()
        // Edit another one
        composeRule.onNode(hasContentDescription("Edit") and hasAnyAncestor(itemMatchers[4])).performClick()

        // Check that we edit the clicked screen
        assertEquals(EditScoreRoute(itemIds[4]), navigator.currentRoute())
    }

    @Test
    fun testEditScore_toggleFavorite() {
        val item1 = runBlocking { dao.insertScore(dummyScore(score = 1, favorite = false)) }
        val item2 = runBlocking { dao.insertScore(dummyScore(score = 2, favorite = true)) }

        val navigator = testMainNavigator()

        composeRule.setContent {
            MainContent(navigator = navigator)
        }
        val toggleFavorite = composeRule.onNode(hasContentDescription("Favorite"))

        fun isFavorite(scoreId: Long): Boolean? = runBlocking { dao.getScore(scoreId)?.favorite }

        // Check non favorite item
        navigator.navigate(EditScoreRoute(item1))
        assertEquals(false, isFavorite(item1))
        toggleFavorite.performClick()
        assertEquals(true, isFavorite(item1))
        toggleFavorite.performClick()
        assertEquals(false, isFavorite(item1))

        // Already favorite item
        navigator.navigate(EditScoreRoute(item2))
        assertEquals(true, isFavorite(item2))
        toggleFavorite.performClick()
        assertEquals(false, isFavorite(item2))
        toggleFavorite.performClick()
        assertEquals(true, isFavorite(item2))
    }

    @Test
    fun testHome_editPending() {
        val navigator = testMainNavigator()
        navigator.navigate(HomeRoute)

        composeRule.setContent {
            MainContent(navigator = navigator)
        }

        val homeEditPending = composeRule.onNode(hasTestTag("EditPending"))
        val editScreenFillLater = hasContentDescription("Fill later")

        val pendingIds = mutableListOf<Long>()

        // Check list of edited pending IDs
        fun checkPendingEdit() {
            for (id in pendingIds) {
                assertEquals(EditScoreRoute(id), navigator.currentRoute())
                composeRule.onNode(editScreenFillLater).performClick()
            }
        }

        // Initial state: no pending score, no button
        navigateAndBack(navigator, SettingsRoute)
        homeEditPending.assertDoesNotExist()

        // Add few validated scores, still no button
        runBlocking {
            dao.insertScore(dummyScore(score = 1))
            dao.insertScore(dummyScore(score = 2))
        }
        navigateAndBack(navigator, SettingsRoute)
        homeEditPending.assertDoesNotExist()

        // Add one pending score, button appears
        runBlocking {
            pendingIds.add(dao.insertScore(dummyScore(score = 3, validated = false)))
        }
        navigateAndBack(navigator, SettingsRoute)
        homeEditPending.performClick()
        checkPendingEdit()

        // Add more pending scores, this will check the order
        runBlocking {
            pendingIds.add(dao.insertScore(dummyScore(score = 4, validated = false)))
            dao.insertScore(dummyScore(score = 5))
            pendingIds.add(dao.insertScore(dummyScore(score = 6, validated = false)))
            pendingIds.add(dao.insertScore(dummyScore(score = 7, validated = false)))
        }
        navigateAndBack(navigator, SettingsRoute)
        homeEditPending.performClick()
        checkPendingEdit()
    }
}


private fun dummyScore(
    playedAt: String? = null,
    game: String = "dummy",
    score: Int? = 100_000,
    stage: String? = "Some Stage",
    values: PlayerScoreValues = mapOf(),
    validated: Boolean = true,
    favorite: Boolean = false,
    screen: String? = "dummy.screen",
    playerIndex: Int? = 0,
): Score = Score(
    id = 0,
    playedAt = if (playedAt == null) Clock.System.now() else Instant.parse(playedAt),
    game = game,
    score = score,
    stage = stage,
    values = values,
    validated = validated,
    favorite = favorite,
    screen = screen,
    playerIndex = playerIndex,
)
