package dev.wifivc.app.ui.ride

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.wifivc.app.FakeZoneActions
import dev.wifivc.app.PHONE
import dev.wifivc.app.R
import dev.wifivc.app.audio.AudioView
import dev.wifivc.app.channel
import dev.wifivc.app.connected
import dev.wifivc.app.member
import dev.wifivc.app.player
import dev.wifivc.app.queueItem
import dev.wifivc.app.room.EMPTY_ROOM
import dev.wifivc.app.settings.AppSettings
import dev.wifivc.app.settings.Language
import dev.wifivc.app.settings.TalkChoice
import dev.wifivc.app.showApp
import dev.wifivc.app.ui.Place
import dev.wifivc.app.ui.theme.Night
import dev.wifivc.app.ui.theme.Palette
import dev.wifivc.app.ui.theme.Snow
import dev.wifivc.app.words
import dev.wifivc.engine.HubView
import dev.wifivc.engine.Link
import dev.wifivc.engine.LinkProblem
import dev.wifivc.engine.RoomState
import dev.wifivc.engine.TalkMode
import dev.wifivc.engine.model.MemberKind
import dev.wifivc.engine.model.PlayerStatus
import dev.wifivc.engine.model.Role
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = PHONE)
class RideScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val fake = FakeZoneActions()
    private val settings = AppSettings()

    private fun ui(room: RoomState = connected(), chosen: AppSettings = settings, mayRecord: Boolean = true) =
        rideUi(room, chosen, AudioView(), PhoneView(-60, 80, mayRecord), unread = 2)

    private val busyRoom: RoomState
        get() = connected {
            copy(
                members = listOf(member("Mina", battery = 80u, signalDbm = -60), member("Joon", talking = true), member("Ari", muted = true), member("DJ_Mina", kind = MemberKind.DJ)),
                hub = HubView("Mina", "http://192.168.8.2:8080", null, false, Role.MEMBER, myId = "w:1"),
                player = player(PlayerStatus.PLAYING, queueItem(1UL, "Wind")),
            )
        }

    private fun show(
        ui: RideUi,
        locked: Boolean = false,
        palette: Palette = Night,
        language: Language = Language.English,
        fontScale: Float? = null,
        onLock: (Boolean) -> Unit = {},
        go: (Place) -> Unit = {},
    ) = rule.showApp(palette, language, fontScale = fontScale) { RideContent(ui, locked, onLock, go, fake.actions, {}, {}) }

    /** A word can be on the screen twice, for example in the status and in the zone. */
    private fun shows(text: String) {
        assertTrue("'$text' is not shown", rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty())
    }

    private fun english(id: Int, vararg args: Any) = words(Language.English, id, *args)

    // Size

    @Test
    fun everyClickableThingIsAtLeast72dpWide_andHigh() {
        show(ui(busyRoom))
        val count = rule.onAllNodes(hasClickAction()).fetchSemanticsNodes().size
        assertTrue("There should be several buttons", count >= 6)
        repeat(count) { index ->
            rule.onAllNodes(hasClickAction())[index].assertWidthIsAtLeast(72.dp).assertHeightIsAtLeast(72.dp)
        }
    }

    @Test
    fun theTalkZoneIsBigEnough() {
        show(ui())
        val zone = rule.onNodeWithText(english(R.string.zone_hold))
        zone.assertHeightIsAtLeast(280.dp)
        val share = zone.getUnclippedBoundsInRoot().height.value / rule.onRoot().getUnclippedBoundsInRoot().height.value
        assertTrue("The zone is $share of the screen", share >= 0.44f)
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-xxhdpi")
    fun theTalkZoneIsBigOnASmallPhoneToo() {
        show(ui())
        val zone = rule.onNodeWithText(english(R.string.zone_hold))
        zone.assertHeightIsAtLeast(280.dp)
        val share = zone.getUnclippedBoundsInRoot().height.value / rule.onRoot().getUnclippedBoundsInRoot().height.value
        assertTrue("The zone is $share of the screen", share >= 0.44f)
    }

    // Touch

    @Test
    fun holdingTheZoneTalksUntilTheHandIsGone() {
        show(ui())
        val zone = rule.onNodeWithText(english(R.string.zone_hold))
        zone.performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(200)
        assertEquals(listOf("talk:true"), fake.calls)
        zone.performTouchInput { up() }
        rule.waitForIdle()
        assertEquals(listOf("talk:true", "talk:false"), fake.calls)
    }

    @Test
    fun aTouchShorterThan40MillisecondsDoesNothing() {
        show(ui())
        rule.onNodeWithText(english(R.string.zone_hold)).performTouchInput {
            down(center)
            advanceEventTime(20)
            up()
        }
        rule.mainClock.advanceTimeBy(200)
        assertEquals(emptyList<String>(), fake.calls)
    }

    @Test
    fun lockedThereIsOnlyTheUnlockZone() {
        show(ui(), locked = true)
        assertEquals(1, rule.onAllNodes(hasClickAction()).fetchSemanticsNodes().size)
        rule.onNodeWithText(english(R.string.unlock)).assertIsDisplayed()
        rule.onAllNodes(hasText(english(R.string.zone_hold))).assertCountEquals(0)
    }

    @Test
    fun unlockingNeedsTwoSecondsOfHolding() {
        var locked = true
        show(ui(), locked = true, onLock = { locked = it })
        val before = rule.mainClock.currentTime
        // The test clock runs on by itself until the ring is full, so the time it took is the time of holding.
        rule.onNodeWithText(english(R.string.unlock)).performTouchInput { down(center) }
        rule.waitForIdle()
        val held = rule.mainClock.currentTime - before
        assertEquals(false, locked)
        assertTrue("Unlocked after only $held ms", held >= 2_000)
    }

    @Test
    fun aTouchThatEndsEarlyDoesNotUnlock() {
        var locked = true
        show(ui(), locked = true, onLock = { locked = it })
        rule.onNodeWithText(english(R.string.unlock)).performTouchInput {
            down(center)
            up()
        }
        rule.waitForIdle()
        assertTrue(locked)
    }

    // Words

    private fun states(language: Language) {
        val state = mutableStateOf(ui())
        rule.showApp(language = language) { RideContent(state.value, false, {}, {}, fake.actions, {}, {}) }
        fun check(next: RideUi, vararg ids: Int) {
            state.value = next
            rule.waitForIdle()
            ids.forEach { shows(words(language, it)) }
        }
        check(ui(EMPTY_ROOM), R.string.zone_join, R.string.status_offline)
        check(ui(EMPTY_ROOM.copy(link = Link.Connecting)), R.string.zone_joining, R.string.zone_joining_hint)
        check(ui(EMPTY_ROOM.copy(link = Link.Failed(LinkProblem.WrongPassword))), R.string.link_wrong_password, R.string.zone_trouble_hint)
        check(ui(connected(), mayRecord = false), R.string.zone_allow_mic)
        check(ui(connected { copy(muted = true) }), R.string.zone_muted_hint)
        check(ui(connected { copy(muted = true, deafened = true) }), R.string.status_silent)
        check(ui(connected()), R.string.zone_hold)
        check(ui(connected { copy(talking = true) }), R.string.zone_talking)
        check(ui(connected(), settings.copy(talk = TalkChoice(mode = TalkMode.TAP))), R.string.zone_tap)
        check(ui(connected(), settings.copy(talk = TalkChoice(mode = TalkMode.VOICE))), R.string.zone_voice, R.string.zone_voice_hint)
        check(ui(connected { copy(channels = listOf(channel(1u, "Slope"))) }), R.string.menu, R.string.lock, R.string.no_dj)
    }

    @Test
    fun theStatesShowTheirWordsInEnglish() = states(Language.English)

    @Test
    fun theStatesShowTheirWordsInKorean() = states(Language.Korean)

    @Test
    fun nightInEnglish() = renders(Night, Language.English)

    @Test
    fun nightInKorean() = renders(Night, Language.Korean)

    @Test
    fun snowInEnglish() = renders(Snow, Language.English)

    @Test
    fun snowInKorean() = renders(Snow, Language.Korean)

    private fun renders(palette: Palette, language: Language) {
        show(ui(busyRoom), palette = palette, language = language)
        rule.onNodeWithText(words(language, R.string.zone_hold)).assertIsDisplayed()
        shows("Mina")
        shows(words(language, R.string.music_on))
    }

    // Big letters

    private fun noWordIsCut(language: Language) {
        show(ui(), language = language, fontScale = 1.5f)
        val word = words(language, R.string.zone_hold)
        val text = rule.onNodeWithText(word, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val zone = rule.onNodeWithText(word).fetchSemanticsNode().boundsInRoot
        assertTrue("The word $word is cut: $text in $zone", text.left >= zone.left && text.right <= zone.right && text.top >= zone.top && text.bottom <= zone.bottom)
    }

    @Test
    fun withBigLettersTheWordsOfTheZoneStayWholeInEnglish() = noWordIsCut(Language.English)

    @Test
    fun withBigLettersTheWordsOfTheZoneStayWholeInKorean() = noWordIsCut(Language.Korean)
}
