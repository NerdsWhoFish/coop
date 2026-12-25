package fish.nerdswhofish.coop.child.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import fish.nerdswhofish.coop.child.updates.AndroidRelease
import fish.nerdswhofish.coop.child.updates.InstallState
import fish.nerdswhofish.coop.child.updates.ReleaseInstaller
import kotlinx.coroutines.launch

@Composable
internal fun RequiredUpdateScreen(release: AndroidRelease, onCheckAgain: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by ReleaseInstaller.state.collectAsState()
    val busy = state == InstallState.INSTALLING || state == InstallState.CONFIRM
    Column(
        Modifier.padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Time to update Cooper Watch", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Text(
            "Ask a grown-up to install version ${release.versionName}. You’ll stay paired to your Coop.",
            textAlign = TextAlign.Center,
        )
        when (state) {
            InstallState.INSTALLING -> LoadingPanel("Preparing the update…")
            InstallState.CONFIRM -> Text("Confirm the update in Android’s installer.")
            InstallState.FAILED -> Text("Couldn't install the update. Try again.", color = MaterialTheme.colorScheme.error)
            InstallState.IDLE -> Unit
        }
        Button(
            enabled = !busy,
            onClick = {
                if (context.packageManager.canRequestPackageInstalls()) {
                    scope.launch { ReleaseInstaller.install(context, release) }
                } else {
                    ReleaseInstaller.openPermissionSettings(context)
                }
            },
        ) {
            Text("Install update")
        }
        TextButton(enabled = !busy, onClick = onCheckAgain) { Text("Check again") }
    }
}
