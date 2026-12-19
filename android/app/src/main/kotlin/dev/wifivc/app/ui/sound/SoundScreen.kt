package dev.wifivc.app.ui.sound

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.wifivc.app.R
import dev.wifivc.app.audio.SoundPath
import dev.wifivc.app.settings.AudioMode
import dev.wifivc.app.ui.components.Card
import dev.wifivc.app.ui.components.Choices
import dev.wifivc.app.ui.components.Fact
import dev.wifivc.app.ui.components.Notice
import dev.wifivc.app.ui.components.Screen
import dev.wifivc.app.ui.components.title
import dev.wifivc.app.ui.theme.LocalPalette

/** Where the sound comes from and where it goes. */
@Composable
fun SoundScreen(onBack: () -> Unit, model: SoundViewModel = hiltViewModel()) {
    val ui by model.ui.collectAsStateWithLifecycle()
    SoundContent(ui ?: return, model::choose, onBack)
}

@Composable
internal fun SoundContent(ui: SoundUi, onChoose: (AudioMode) -> Unit, onBack: () -> Unit) {
    Screen(stringResource(R.string.sound_title), onBack) {
        if (ui.active && ui.audio.earwear == null) {
            Notice(stringResource(R.string.sound_no_earwear), LocalPalette.current.warn, R.drawable.ic_headphones)
        }
        Choices(
            listOf(
                Triple(AudioMode.Earwear, AudioMode.Earwear.title(), stringResource(R.string.sound_earwear_hint)),
                Triple(AudioMode.PhoneMic, AudioMode.PhoneMic.title(), stringResource(R.string.sound_phone_mic_hint)),
                Triple(AudioMode.Auto, AudioMode.Auto.title(), stringResource(R.string.sound_auto_hint)),
            ),
            ui.mode,
            onChoose,
        )
        if (ui.active) {
            Card(title = stringResource(R.string.sound_now)) {
                Fact(stringResource(R.string.sound_you_hear), ui.audio.earwear ?: stringResource(R.string.sound_phone))
                Fact(stringResource(R.string.sound_microphone), if (ui.audio.phoneMic) stringResource(R.string.sound_phone) else ui.audio.earwear.orEmpty())
                Fact(
                    stringResource(R.string.sound_quality),
                    stringResource(if (ui.audio.path == SoundPath.Call) R.string.sound_quality_call else R.string.sound_quality_music),
                )
            }
        }
    }
}
