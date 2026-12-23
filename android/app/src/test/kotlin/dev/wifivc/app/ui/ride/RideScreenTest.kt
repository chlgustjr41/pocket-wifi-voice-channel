package dev.wifivc.app.ui.ride

import androidx.compose.ui.test.hasStateDescription
import dev.wifivc.app.otherApp
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.wifivc.app.race
import dev.wifivc.app.FakeZoneActions
import dev.wifivc.app.PHONE
import dev.wifivc.app.R
import dev.wifivc.app.assertMissing
import dev.wifivc.app.assertShows
import dev.wifivc.app.audio.AudioView
import dev.wifivc.app.channel
import dev.wifivc.app.connected
import dev.wifivc.app.hub
import dev.wifivc.app.member
import dev.wifivc.app.network.NameHidden
import dev.wifivc.app.network.WifiProblem
import dev.wifivc.app.network.WifiView
import dev.wifivc.app.player
import dev.wifivc.app.press
import dev.wifivc.app.queueItem
import dev.wifivc.app.room.EMPTY_ROOM
import dev.wifivc.app.settings.AppSettings
import dev.wifivc.app.settings.HostChoice
import dev.wifivc.app.settings.Language
import dev.wifivc.app.settings.Slope
import dev.wifivc.app.settings.TalkChoice
import dev.wifivc.app.showApp
import dev.wifivc.app.tap
import dev.wifivc.app.slope.Fix
import dev.wifivc.app.slope.Resorts
import dev.wifivc.app.slope.RunMatcherTest
import dev.wifivc.app.ui.map.ChooserActions
import dev.wifivc.app.ui.map.ChooserContent
import dev.wifivc.app.ui.map.Here
import dev.wifivc.app.ui.map.SlopeUi
import dev.wifivc.app.ui.race.BoardActions
import dev.wifivc.app.ui.Place
import dev.wifivc.app.ui.theme.Night
import dev.wifivc.app.ui.theme.Palette
import dev.wifivc.app.ui.theme.Snow
import dev.wifivc.app.words
import dev.wifivc.engine.Link
import dev.wifivc.engine.LinkProblem
import dev.wifivc.engine.RoomState
import dev.wifivc.engine.TalkMode
import dev.wifivc.engine.model.Member
import dev.wifivc.engine.model.MemberKind
import dev.wifivc.engine.model.PlayerStatus
import dev.wifivc.engine.model.Role
import dev.wifivc.engine.model.RunState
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
    private val did = mutableListOf<String>()
    private val actions = RideActions(
        mute = { did += "mute:$it" },
        silence = { did += "silence:$it" },
        player = { did += it.javaClass.simpleName },
        setMusicOn = { did += "on:$it" },
        setMusicVolume = { did += "music:$it" },
        setMicVolume = { did += "mic:$it" },
        changeDj = { change -> did += change(HostChoice()).let { "dj:${it.groupVolume}:${it.ridersControl}:${it.duck}" } },
        setVolume = { name, volume -> did += "volume:$name:$volume" },
        remove = { did += "remove:$it" },
        mark = { id, mark -> did += "$mark:$id" },
        say = { did += "say:$it" },
        openWifi = { did += "wifi" },
        board = BoardActions({ done ->
            val use = { slope: Slope? ->
                did += "race:${slope?.name}"
                done()
            }
            ChooserContent(SlopeUi(slopes = listOf(Slope("Powder", 800)), mayRace = true), ChooserActions({}, use, {}, {}, {}))
        }, {}, { did += "endRace" }, { did += "reset" }, { did += "delete" }, { _, title -> did += title }),
        changeChannel = { did += "channel:$it" },
        leave = { did += "leave" },
    )

    private fun ui(room: RoomState = connected(), chosen: AppSettings = settings, mayRecord: Boolean = true) =
        rideUi(room, chosen, AudioView(), PhoneView(-60, mayRecord, WifiView("Slope Wi-Fi")), unread = 2)

    private val busyRoom: RoomState
        get() = connected {
            copy(
                members = listOf(member("me", id = "m:me"), member("Mina", battery = 80u, signalDbm = -60), member("Joon", talking = true), member("Ari", muted = true), member("DJ_Mina", kind = MemberKind.DJ)),
                hub = hub(),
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
    ) = rule.showApp(palette, language, fontScale = fontScale) { RideContent(ui, locked, onLock, go, fake.actions, actions) }

    private fun open(name: String) {
        rule.press(name, exact = true)
        rule.waitForIdle()
    }

    private fun openMedia() = open(english(R.string.ride_media))

    /** A word can be on the screen twice, for example in the status and in the zone. */
    private fun shows(text: String) = rule.assertShows(text)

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
    fun everythingInThePanelsIsAtLeast72dpWide_andHigh() {
        show(ui(busyRoom.copy(hub = hub(isMine = true, Role.HOST)), settings.copy(host = HostChoice(slopes = listOf(Slope("Powder", 800))))))
        // A switch reacts with its whole line, but it is as high as on the other pages.
        for (name in listOf("Slope", english(R.string.ride_media), "Mina", "DJ_Mina", english(R.string.ride_me, "me"))) {
            open(name)
            repeat(rule.onAllNodes(hasClickAction()).fetchSemanticsNodes().size) { index ->
                rule.onAllNodes(hasClickAction())[index].assertWidthIsAtLeast(72.dp).assertHeightIsAtLeast(72.dp)
            }
        }
    }

    private fun shareOfTheZone(): Float {
        val zone = rule.onNodeWithText(english(R.string.zone_hold))
        zone.assertHeightIsAtLeast(168.dp)
        return zone.getUnclippedBoundsInRoot().height.value / rule.onRoot().getUnclippedBoundsInRoot().height.value
    }

    @Test
    fun theTalkZoneIsBigEnoughAndLeavesRoom() {
        show(ui())
        assertTrue("${shareOfTheZone()}", shareOfTheZone() in 0.2f..0.3f)
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-xxhdpi")
    fun onASmallPhoneTheZoneIsNotSmaller() {
        show(ui())
        assertTrue("${shareOfTheZone()}", shareOfTheZone() in 0.25f..0.33f)
    }

    // Panels in the place of the talk zone

    @Test
    fun theMusicOpensInThePlaceOfTheTalkZone() {
        show(ui(busyRoom))
        rule.assertMissing(english(R.string.action_pause))
        openMedia()
        rule.assertMissing(english(R.string.zone_hold))
        shows("Mina")
        listOf(R.string.music_previous, R.string.action_pause, R.string.action_next, R.string.music_shuffle_off, R.string.less, R.string.more, R.string.music_for_me).forEach { rule.press(english(it)) }
        assertEquals(listOf("Previous", "Pause", "Next", "Shuffle", "music:24", "music:26", "on:false"), did)
        rule.press(english(R.string.close))
        rule.waitForIdle()
        shows(english(R.string.zone_hold))
    }

    @Test
    fun aPanelClosesByItselfWhenNobodyTouchesIt() {
        rule.mainClock.autoAdvance = false
        show(ui(busyRoom))
        rule.mainClock.advanceTimeBy(500)
        rule.press("Joon")
        rule.mainClock.advanceTimeBy(PANEL_CLOSES_MS - 3_000)
        shows(english(R.string.riders_volume))
        // A touch starts the time again.
        rule.press(english(R.string.more))
        rule.mainClock.advanceTimeBy(PANEL_CLOSES_MS - 3_000)
        shows(english(R.string.riders_volume))
        rule.mainClock.advanceTimeBy(4_000)
        rule.assertMissing(english(R.string.riders_volume))
        shows(english(R.string.zone_hold))
    }

    @Test
    fun thePanelStaysOpenWhileTheHostWaitsForTheGps() {
        var here by mutableStateOf(Here(on = true))
        val waiting = RideActions(
            actions.mute, actions.silence, actions.player, actions.setMusicOn, actions.setMusicVolume, actions.setMicVolume, actions.changeDj, actions.setVolume, actions.remove, actions.mark, actions.say, actions.openWifi,
            board = BoardActions({
                val resort = RunMatcherTest.resort("northstar-ca")
                ChooserContent(SlopeUi(Resorts(listOf(resort), resort), here, mayRace = true), ChooserActions({}, {}, {}, {}, {}))
            }, {}, {}, {}, {}, { _, _ -> }),
            actions.changeChannel, actions.leave,
        )
        rule.mainClock.autoAdvance = false
        rule.showApp { RideContent(ui(busyRoom.copy(hub = hub(isMine = true, Role.HOST))), false, {}, {}, fake.actions, waiting) }
        rule.mainClock.advanceTimeBy(500)
        rule.press(english(R.string.ride_media))
        rule.mainClock.advanceTimeBy(1_000)
        rule.press(english(R.string.race_title), exact = true)
        rule.mainClock.advanceTimeBy(1_000)
        rule.press(english(R.string.race_start))
        rule.mainClock.advanceTimeBy(3 * PANEL_CLOSES_MS)
        shows(english(R.string.race_waiting))
        // The place is there, so the usual time begins.
        rule.runOnUiThread {
            here = Here(on = true, Fix(39.24577, -120.1402, 5.0))
            Snapshot.sendApplyNotifications()
        }
        rule.mainClock.advanceTimeBy(PANEL_CLOSES_MS - 3_000)
        shows(english(R.string.slope_near))
        rule.mainClock.advanceTimeBy(5_000)
        rule.assertMissing(english(R.string.slope_near))
    }

    @Test
    fun aRiderOpensTheirOwnVolume() {
        show(ui(busyRoom, settings.copy(riderVolumes = mapOf("Joon" to 60))))
        open("Joon")
        rule.press(english(R.string.more))
        rule.press(english(R.string.riders_mute))
        assertEquals(listOf("volume:Joon:61", "volume:Joon:0"), did)
        rule.assertMissing(english(R.string.riders_remove))
        // The next rider takes the place, and a second touch closes it.
        open("Mina")
        rule.press(english(R.string.more))
        assertEquals("volume:Mina:26", did.last())
        rule.onAllNodesWithText("Mina").onFirst().tap()
        rule.waitForIdle()
        shows(english(R.string.zone_hold))
    }

    @Test
    fun theHostSetsTheMusicOfEverybodyBehindTheTileOfTheDj() {
        var place: Place? = null
        show(ui(busyRoom.copy(hub = hub(isMine = true, Role.HOST))), go = { place = it })
        shows("Wind")
        open("DJ_Mina")
        shows(english(R.string.host_music_volume))
        rule.onAllNodesWithContentDescription(english(R.string.less)).onFirst().tap()
        rule.press(english(R.string.host_riders_control))
        rule.press(english(R.string.host_duck))
        assertEquals(listOf("dj:79:true:true", "dj:80:false:true", "dj:80:true:false"), did)
        rule.press(english(R.string.ride_dj_more))
        assertEquals(Place.Music, place)
        // A second touch closes it.
        rule.onAllNodesWithText("DJ_Mina").onFirst().tap()
        rule.waitForIdle()
        shows(english(R.string.zone_hold))
    }

    @Test
    fun aRiderOnlyChangesTheMusicForTheirOwnEars() {
        show(ui(busyRoom))
        open("DJ_Mina")
        rule.assertMissing(english(R.string.host_music_volume))
        rule.assertMissing(english(R.string.host_riders_control))
        rule.press(english(R.string.more))
        rule.press(english(R.string.music_for_me))
        assertEquals(listOf("music:26", "on:false"), did)
    }

    @Test
    fun myNameIsTheFirstAndHasMyMicrophoneAndSound() {
        show(ui(busyRoom))
        rule.assertMissing(english(R.string.ride_mic_volume))
        open(english(R.string.ride_me, "me"))
        rule.press(english(R.string.more))
        rule.press(english(R.string.ride_mic), exact = true)
        rule.press(english(R.string.ride_sound), exact = true)
        assertEquals(listOf("mic:26", "mute:true", "silence:true"), did)
        assertEquals("me", ui(busyRoom).riders.first().name)
    }

    @Test
    fun theLeaveButtonIsAlwaysThereAndTheHostGetsAQuestion() {
        val state = mutableStateOf(ui(busyRoom))
        rule.showApp { RideContent(state.value, false, {}, {}, fake.actions, actions) }
        rule.press(english(R.string.ride_leave))
        assertEquals(listOf("leave"), did)
        state.value = ui(busyRoom.copy(hub = hub(isMine = true, Role.HOST)))
        rule.waitForIdle()
        open(english(R.string.ride_leave))
        shows(english(R.string.ride_leave_ask))
        assertEquals(1, did.size)
        rule.onAllNodesWithText(english(R.string.ride_leave)).onLast().tap()
        assertEquals(listOf("leave", "leave"), did)
        state.value = ui(EMPTY_ROOM)
        rule.waitForIdle()
        rule.assertMissing(english(R.string.ride_leave))
    }

    @Test
    fun theVoiceBarsKeepTheLastMoments() {
        var voices = Voices().next(mapOf("m:1" to 0.5f)).next(mapOf("m:1" to 0.9f, "m:2" to 0.2f))
        assertEquals(listOf(0f, 0.5f, 0.9f), voices.of("m:1").takeLast(3))
        assertEquals(Voices.BARS, voices.of("m:2").size)
        assertTrue(voices.of("m:3").all { it == 0f })
        repeat(Voices.BARS) { voices = voices.next(emptyMap()) }
        assertEquals(Voices(), voices)
    }

    private fun running(state: RunState, racing: Boolean) = ui(
        connected {
            copy(members = listOf(member("me", id = "m:me", run = state)), hub = hub(), race = if (racing) race("Powder", 800u, emptyList()) else null)
        },
    )

    @Test
    fun theRaceButtonSaysGoAndThenGoal() {
        val state = mutableStateOf(running(RunState.NONE, racing = true))
        rule.showApp { RideContent(state.value, false, {}, {}, fake.actions, actions) }
        rule.press(english(R.string.run_go), exact = true)
        state.value = running(RunState.RUNNING, racing = true)
        rule.waitForIdle()
        rule.press(english(R.string.run_goal))
        assertEquals(listOf("say:/go", "say:/goal"), did)
    }

    @Test
    fun aRiderThrowsTheRunAwayAfterAQuestion() {
        val state = mutableStateOf(running(RunState.NONE, racing = true))
        rule.showApp { RideContent(state.value, false, {}, {}, fake.actions, actions) }
        val cancel = { rule.onNodeWithContentDescription(english(R.string.run_cancel)) }
        cancel().assertDoesNotExist()
        state.value = running(RunState.RUNNING, racing = true)
        rule.waitForIdle()
        cancel().tap()
        rule.waitForIdle()
        rule.press(english(R.string.run_keep))
        assertEquals(emptyList<String>(), did)
        cancel().tap()
        rule.waitForIdle()
        rule.press(english(R.string.run_drop))
        assertEquals(listOf("say:/cancel"), did)
    }

    private fun racing(joon: Member, isHost: Boolean = true) = ui(
        busyRoom.copy(
            hub = if (isHost) hub(isMine = true, Role.HOST) else hub(),
            race = race("Powder", 800u, emptyList()),
            members = listOf(member("me", id = "m:me"), joon),
        ),
    )

    @Test
    fun theHostRecordsTheRunOfAnotherRider() {
        val state = mutableStateOf(racing(member("Joon")))
        rule.showApp { RideContent(state.value, false, {}, {}, fake.actions, actions) }
        open("Joon")
        shows(english(R.string.run_record))
        rule.onAllNodes(hasText(english(R.string.run_go)) and hasClickAction()).assertCountEquals(1)
        rule.press(english(R.string.run_go), exact = true)
        state.value = racing(member("Joon", run = RunState.RUNNING, runSince = (System.currentTimeMillis() - 83_000).toULong()))
        rule.waitForIdle()
        rule.press(english(R.string.cancel))
        rule.press(english(R.string.run_goal))
        assertEquals(listOf("GO:m:Joon", "CANCEL:m:Joon", "GOAL:m:Joon"), did)
    }

    @Test
    fun aRiderCannotRecordForSomebodyElse() {
        show(racing(member("Joon"), isHost = false))
        open("Joon")
        rule.assertMissing(english(R.string.run_record))
    }

    @Test
    fun onARunTheTimeIsThereInsteadOfTheVoice() {
        show(racing(member("Joon", talking = true, run = RunState.RUNNING, runSince = (System.currentTimeMillis() - 83_400).toULong())))
        rule.onNodeWithText("1:23", substring = true).assertIsDisplayed()
    }

    @Test
    fun whoCannotBeHeardDoesNotLookLikeTalking() {
        val room = busyRoom.copy(members = listOf(member("me", id = "m:me"), member("Mina", talking = true, muted = true), member("Joon", talking = true)))
        show(ui(room, settings.copy(riderVolumes = mapOf("Joon" to 0))))
        shows(english(R.string.rider_muted))
        shows(english(R.string.rider_silenced))
        rule.assertMissing(english(R.string.rider_talking))
        rule.onAllNodes(hasStateDescription(english(R.string.rider_talking))).assertCountEquals(0)
    }

    @Test
    fun withoutARaceThereAreNoRaceButtons() {
        show(running(RunState.NONE, racing = false))
        rule.assertMissing(english(R.string.run_go))
        rule.assertMissing(english(R.string.run_goal))
        openMedia()
        rule.assertMissing(english(R.string.race_start))
    }

    @Test
    fun theChannelOpensTheListAndTheOtherOneIsOneTouchAway() {
        show(ui(busyRoom.copy(channels = listOf(channel(1u, "Slope"), channel(2u, "Lift"), channel(3u, "Lodge")))))
        rule.onNodeWithText("Slope").tap()
        rule.waitForIdle()
        shows("Mina")
        rule.press("Lodge")
        rule.waitForIdle()
        shows(english(R.string.zone_hold))
        assertEquals(listOf("channel:3"), did)
        // My own channel only closes the list.
        rule.onNodeWithText("Slope").tap()
        rule.waitForIdle()
        rule.press(english(R.string.riders_here))
        rule.waitForIdle()
        shows(english(R.string.zone_hold))
        assertEquals(1, did.size)
    }

    @Test
    fun theHostStartsARaceHereAndHasNoMusicVolume() {
        val room = busyRoom.copy(hub = hub(isMine = true, Role.HOST))
        val chosen = settings.copy(host = HostChoice(slopes = listOf(Slope("Powder", 800))))
        val state = mutableStateOf(ui(room, chosen))
        rule.showApp { RideContent(state.value, false, {}, { did += it.name }, fake.actions, actions) }
        openMedia()
        rule.assertMissing(english(R.string.music_my_volume))
        rule.press(english(R.string.race_title), exact = true)
        rule.press(english(R.string.race_start))
        rule.press("Powder")
        state.value = ui(room.copy(race = race("Powder", 800u, emptyList())), chosen)
        rule.waitForIdle()
        shows("Powder · " + english(R.string.race_metres, 800))
        rule.press(english(R.string.race_end))
        assertEquals(listOf("race:Powder"), did)
        // Only after the question.
        rule.press(english(R.string.race_stop))
        assertEquals("endRace", did.last())
    }

    @Test
    fun theStatusHelpsWithTheWifi() {
        val room = connected()
        show(rideUi(room, settings, AudioView(), PhoneView(wifi = WifiView(hidden = NameHidden.NotAllowed)), unread = 0))
        rule.press(english(R.string.wifi_unnamed))
        assertEquals(listOf("wifi"), did)
    }

    @Test
    fun onAnotherWifiTheZoneOpensTheWifiList() {
        val room = EMPTY_ROOM.copy(link = Link.Waiting)
        show(rideUi(room, settings, AudioView(), PhoneView(wifi = WifiView("Cafe", "Slope Wi-Fi", WifiProblem.OtherWifi)), unread = 0))
        rule.press(english(R.string.zone_other_wifi))
        assertEquals(listOf("openWifi"), fake.calls)
        shows(english(R.string.wifi_wrong_name, "Cafe"))
        shows(english(R.string.zone_wifi_hint_name, "Slope Wi-Fi"))
    }

    @Test
    fun afterGivingUpOneTouchTriesAgain() {
        show(ui(EMPTY_ROOM.copy(link = Link.Failed(LinkProblem.NoAnswer))))
        rule.press(english(R.string.link_no_answer))
        assertEquals(listOf("join"), fake.calls)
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
        rule.showApp(language = language) { RideContent(state.value, false, {}, {}, fake.actions, actions) }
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
        check(ui(connected { copy(channels = listOf(channel(1u, "Slope"))) }), R.string.lock, R.string.ride_media)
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
        shows("Slope Wi-Fi")
        rule.press(words(language, R.string.ride_media))
        rule.waitForIdle()
        shows("Wind")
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

    @Test
    fun theMusicAndTheRaceShareOneBox() {
        show(ui(busyRoom.copy(hub = hub(isMine = true, Role.HOST), app = otherApp(songs = 9, current = "2"))))
        openMedia()
        fun close() = rule.onNodeWithContentDescription(english(R.string.close)).getUnclippedBoundsInRoot()
        val music = close()
        rule.assertMissing("App song 3")
        rule.press(english(R.string.music_next))
        shows("App song 7")
        rule.assertMissing("App song 8")
        rule.press("App song 3")
        assertEquals(listOf("Jump"), did)
        rule.press(english(R.string.music_player))
        shows(english(R.string.action_pause))
        assertEquals(music, close())
        rule.press(english(R.string.race_title), exact = true)
        rule.waitForIdle()
        assertEquals(music, close())
    }
}
