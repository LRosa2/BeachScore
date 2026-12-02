package ch.beachscore.app.ui

import android.view.KeyEvent
import ch.beachscore.app.data.Settings
import ch.beachscore.app.fakes.FakeMatchStore
import ch.beachscore.app.fakes.FakeSettingsStore
import ch.beachscore.app.fakes.FakeSpeaker
import ch.beachscore.app.input.OneButton
import ch.beachscore.app.input.RemoteAction
import ch.beachscore.app.input.RemoteKeyInput
import ch.beachscore.app.input.RemoteKeys
import ch.beachscore.app.input.ScoreCommand
import ch.beachscore.app.input.Side
import ch.beachscore.app.score.Language
import ch.beachscore.app.score.Team
import ch.beachscore.app.voice.RejectReason
import ch.beachscore.app.voice.Verdict
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * 3.6.0: one remote button for both teams. Presses are counted until no further press comes
 * within the gap: 2 = Blue point, 3 = Red point, 1 or 4+ = nothing.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ScoreboardViewModelOneButtonTest {

    private val shutter = KeyEvent.KEYCODE_VOLUME_UP
    private val undo = KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
    private val next = KeyEvent.KEYCODE_MEDIA_NEXT
    private val gap = OneButton.DEFAULT_GAP_MS

    private var now = 1_000_000L
    private val matchStore = FakeMatchStore()
    private val mapped = RemoteKeys().assign(RemoteAction.ONE_BUTTON, shutter).assign(RemoteAction.UNDO, undo).assign(RemoteAction.BLUE_POINT, next)
    private val settingsStore = FakeSettingsStore(Settings(language = Language.EN, remoteKeys = mapped))
    private val speaker = FakeSpeaker()
    private val keys = RemoteKeyInput()

    @BeforeEach
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.viewModel(): ScoreboardViewModel =
        ScoreboardViewModel(matchStore, settingsStore, speaker, clock = { now }, remoteKeys = keys).also { runCurrent() }

    private val ScoreboardViewModel.ui get() = uiState.value
    private fun ScoreboardViewModel.points(team: Team) = if (ui.left.team == team) ui.left.points else ui.right.points

    private fun press(code: Int = shutter): Boolean {
        val consumed = keys.onKey(code, KeyEvent.ACTION_DOWN, 0)
        keys.onKey(code, KeyEvent.ACTION_UP, 0)
        return consumed
    }

    /** Presses [n] times, [apart] ms between presses (virtual time and the tap-lock clock alike). */
    private fun TestScope.presses(n: Int, apart: Long = 200) {
        repeat(n) { i ->
            if (i > 0) wait(apart)
            assertTrue(press())
        }
    }

    private fun TestScope.wait(ms: Long) {
        now += ms
        advanceTimeBy(ms)
        runCurrent()
    }

    @Test
    fun `two presses score Blue once the gap has passed`() = runTest {
        val vm = viewModel()
        presses(2)
        wait(gap - 10)
        assertEquals(0, vm.points(Team.BLUE), "a third press could still come")
        wait(20)
        assertEquals(1, vm.points(Team.BLUE))
        assertEquals(0, vm.points(Team.RED))
        val shown = vm.ui.remotePress!!
        assertEquals(RemoteAction.BLUE_POINT, shown.action)
        assertEquals(2, shown.presses)
        assertEquals(Verdict.Accepted(ScoreCommand.TeamPoint(Team.BLUE)), shown.verdict)
        assertEquals("one, zero", speaker.lastText)
    }

    @Test
    fun `three presses score Red`() = runTest {
        val vm = viewModel()
        presses(3)
        wait(gap + 10)
        assertEquals(1, vm.points(Team.RED))
        assertEquals(0, vm.points(Team.BLUE))
        assertEquals(3, vm.ui.remotePress!!.presses)
    }

    @Test
    fun `a single press does nothing and says so`() = runTest {
        val vm = viewModel()
        presses(1)
        wait(gap + 10)
        assertEquals(0, vm.points(Team.BLUE))
        assertEquals(0, vm.points(Team.RED))
        val shown = vm.ui.remotePress!!
        assertEquals(RemoteAction.ONE_BUTTON, shown.action)
        assertEquals(1, shown.presses)
        assertNull(shown.verdict)
        assertFalse(shown.counting)
    }

    @Test
    fun `four or more presses do nothing`() = runTest {
        val vm = viewModel()
        presses(5)
        wait(gap + 10)
        assertEquals(0, vm.points(Team.BLUE))
        assertEquals(0, vm.points(Team.RED))
        assertEquals(5, vm.ui.remotePress!!.presses)
    }

    @Test
    fun `the gap restarts with every press`() = runTest {
        val vm = viewModel()
        presses(3, apart = gap - 100)
        wait(gap + 10)
        assertEquals(1, vm.points(Team.RED))
    }

    @Test
    fun `presses further apart than the gap are separate singles`() = runTest {
        val vm = viewModel()
        presses(1)
        wait(gap + 10)
        presses(1)
        wait(gap + 10)
        assertEquals(0, vm.points(Team.BLUE))
        assertEquals(1, vm.ui.remotePress!!.presses)
    }

    @Test
    fun `while counting the pill shows the presses so far`() = runTest {
        val vm = viewModel()
        presses(2)
        val shown = vm.ui.remotePress!!
        assertTrue(shown.counting)
        assertEquals(2, shown.presses)
        assertEquals(RemoteAction.ONE_BUTTON, shown.action)
    }

    @Test
    fun `a held button counts once`() = runTest {
        val vm = viewModel()
        keys.onKey(shutter, KeyEvent.ACTION_DOWN, 0)
        keys.onKey(shutter, KeyEvent.ACTION_DOWN, 1)
        keys.onKey(shutter, KeyEvent.ACTION_DOWN, 2)
        keys.onKey(shutter, KeyEvent.ACTION_UP, 0)
        wait(200)
        press()
        wait(gap + 10)
        assertEquals(1, vm.points(Team.BLUE), "held + one press = two presses")
    }

    @Test
    fun `opening a panel drops a count in progress`() = runTest {
        val vm = viewModel()
        presses(2)
        vm.onPanelOpen(true)
        wait(gap + 10)
        vm.onPanelOpen(false)
        wait(gap + 10)
        assertEquals(0, vm.points(Team.BLUE))
        assertEquals(0, vm.points(Team.RED))
    }

    @Test
    fun `leaving the scoreboard drops a count in progress`() = runTest {
        val vm = viewModel()
        presses(3)
        vm.onScoreboardVisible(false)
        wait(gap + 10)
        vm.onScoreboardVisible(true)
        wait(gap + 10)
        assertEquals(0, vm.points(Team.RED))
    }

    @Test
    fun `going to the background drops a count in progress`() = runTest {
        val vm = viewModel()
        vm.onForegroundChanged(true)
        presses(2)
        vm.onForegroundChanged(false)
        wait(gap + 10)
        assertEquals(0, vm.points(Team.BLUE))
    }

    @Test
    fun `a count decided inside the tap lock is rejected as locked`() = runTest {
        settingsStore.update { it.copy(tapLockMs = 3000) }
        val vm = viewModel()
        vm.onTap(Side.LEFT)
        presses(3, apart = 10)
        wait(gap + 10)
        assertEquals(0, vm.points(Team.RED))
        assertEquals(Verdict.Rejected(RejectReason.LOCKED), vm.ui.remotePress!!.verdict)
        assertEquals(RemoteAction.RED_POINT, vm.ui.remotePress!!.action)
    }

    @Test
    fun `the gap follows the setting`() = runTest {
        settingsStore.update { it.copy(remoteClickGapMs = 500) }
        val vm = viewModel()
        presses(2, apart = 400)
        wait(510)
        assertEquals(1, vm.points(Team.BLUE))
        presses(2, apart = 600)
        wait(510)
        assertEquals(1, vm.points(Team.BLUE), "600 ms apart: two singles")
    }

    @Test
    fun `other buttons stay immediate`() = runTest {
        val vm = viewModel()
        assertTrue(press(next))
        assertEquals(1, vm.points(Team.BLUE))
        assertTrue(press(undo))
        assertEquals(0, vm.points(Team.BLUE))
    }
}
