package dev.wifivc.app.ui.prompts

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.wifivc.app.R
import dev.wifivc.app.ui.Place
import dev.wifivc.app.ui.components.Card
import dev.wifivc.app.ui.components.Fact
import dev.wifivc.app.ui.components.GloveButton
import dev.wifivc.app.ui.components.Hint
import dev.wifivc.app.ui.components.MainButton
import dev.wifivc.app.ui.components.Notice
import dev.wifivc.app.ui.components.Screen
import dev.wifivc.app.ui.components.shortPrint
import dev.wifivc.app.ui.components.title
import dev.wifivc.app.ui.theme.LocalPalette
import dev.wifivc.engine.LinkProblem

/** Why joining did not work, and what to do about it. */
@Composable
fun TroubleScreen(go: (Place) -> Unit, onBack: () -> Unit, model: TroubleViewModel = hiltViewModel()) {
    val ui by model.ui.collectAsStateWithLifecycle()
    val now = ui
    if (now == null) {
        // It works again, for example after the second try.
        LaunchedEffect(Unit) { onBack() }
        return
    }
    TroubleContent(now, onRetry = {
        model.retry()
        onBack()
    }, onTrust = {
        model.trust(it)
        onBack()
    }, go, onBack)
}

@Composable
internal fun TroubleContent(ui: TroubleUi, onRetry: () -> Unit, onTrust: (String) -> Unit, go: (Place) -> Unit, onBack: () -> Unit) {
    val palette = LocalPalette.current
    val problem = ui.problem
    Screen(stringResource(R.string.trouble_title), onBack) {
        Notice(problem.title(), palette.danger, R.drawable.ic_alert)
        when (problem) {
            LinkProblem.WrongPassword -> {
                Text(stringResource(R.string.trouble_wrong_password))
                MainButton(stringResource(R.string.trouble_open_server), R.drawable.ic_settings, { go(Place.Server) })
            }
            LinkProblem.NameInUse -> {
                Text(stringResource(R.string.trouble_name_in_use, ui.riderName))
                MainButton(stringResource(R.string.try_again), R.drawable.ic_reload, onRetry)
                GloveButton(stringResource(R.string.trouble_change_name), R.drawable.ic_settings, { go(Place.Settings) })
            }
            LinkProblem.NameRefused -> {
                Text(stringResource(R.string.trouble_name_refused, ui.riderName))
                MainButton(stringResource(R.string.trouble_change_name), R.drawable.ic_settings, { go(Place.Settings) })
            }
            is LinkProblem.CertificateChanged -> {
                Text(stringResource(R.string.trouble_certificate))
                Card {
                    Fact(stringResource(R.string.trouble_known), ui.knownFingerprint.orEmpty().shortPrint())
                    Fact(stringResource(R.string.trouble_seen), problem.seen.shortPrint())
                }
                MainButton(stringResource(R.string.trouble_do_not_join), null, onBack)
                GloveButton(stringResource(R.string.trouble_trust), R.drawable.ic_alert, { onTrust(problem.seen) })
            }
            is LinkProblem.Kicked -> {
                Text(stringResource(R.string.trouble_kicked))
                if (problem.reason.isNotBlank()) Hint(problem.reason)
                MainButton(stringResource(R.string.try_again), R.drawable.ic_reload, onRetry)
            }
            LinkProblem.NoAnswer -> {
                Text(stringResource(R.string.trouble_no_answer))
                MainButton(stringResource(R.string.try_again), R.drawable.ic_reload, onRetry)
            }
            is LinkProblem.Refused -> {
                Text(stringResource(R.string.trouble_refused))
                if (problem.reason.isNotBlank()) Hint(problem.reason)
                MainButton(stringResource(R.string.try_again), R.drawable.ic_reload, onRetry)
            }
        }
    }
}
