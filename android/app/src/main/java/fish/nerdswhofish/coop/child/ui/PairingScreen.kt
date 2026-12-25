package fish.nerdswhofish.coop.child.ui

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import fish.nerdswhofish.coop.child.data.ChildRepository
import fish.nerdswhofish.coop.child.data.PairingLink
import fish.nerdswhofish.coop.child.data.ServerAddress
import fish.nerdswhofish.coop.child.links.rememberCoopQrScanner
import kotlinx.coroutines.launch

@Composable
internal fun PairingScreen(
    repository: ChildRepository,
    deviceName: String,
    beforePair: suspend (ServerAddress) -> Boolean,
) {
    var server by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var scannedLink by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val runPairing: (String?) -> Unit = { link ->
        if (!busy) {
            busy = true
            message = null
            focus.clearFocus()
            scope.launch {
                try {
                    childCall {
                        if (link == null) {
                            if (beforePair(ServerAddress.normalize(server))) {
                                repository.pair(server, code, deviceName)
                            }
                        } else if (beforePair(PairingLink.parse(link).server)) {
                            repository.pairLink(link, deviceName)
                        }
                    }.onFailure { message = it.childMessage() }
                } finally {
                    busy = false
                }
            }
        }
    }
    val scan = rememberCoopQrScanner(onCode = { scannedLink = it })
    val canSend = server.isNotBlank() && code.isNotBlank() && !busy
    val compact = LocalConfiguration.current.screenWidthDp < 360

    Box(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.widthIn(max = 480.dp).fillMaxWidth().padding(
                horizontal = if (compact) 12.dp else 24.dp,
                vertical = if (compact) 12.dp else 26.dp,
            ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 22.dp),
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 14.dp),
            ) {
                WatchBrand(Modifier.size(if (compact) 42.dp else 92.dp))
                Text(
                    "Cooper Watch",
                    style = if (compact) MaterialTheme.typography.headlineSmall
                    else MaterialTheme.typography.displaySmall,
                    color = WatchText,
                    textAlign = TextAlign.Center,
                )
                Text(
                    "Ask a grown-up for a pairing code in Cooper The Cop.",
                    style = if (compact) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
                    color = WatchMuted,
                    textAlign = TextAlign.Center,
                )
            }
            Surface(shape = WatchCardShape, color = WatchPanel) {
                Column(
                    Modifier.fillMaxWidth().padding(if (compact) 10.dp else 18.dp),
                    verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 12.dp),
                ) {
                    Button(
                        onClick = scan,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                        colors = ButtonDefaults.buttonColors(containerColor = WatchLime, contentColor = WatchInk),
                    ) {
                        Icon(Icons.Filled.QrCodeScanner, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                        Text("Scan pairing code", fontWeight = FontWeight.Bold)
                    }
                    OutlinedTextField(
                        value = server,
                        onValueChange = { server = it },
                        label = { Text("Coop server address") },
                        singleLine = true,
                        enabled = !busy,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = code,
                        onValueChange = { code = it },
                        label = { Text("Pairing code") },
                        singleLine = true,
                        enabled = !busy,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { if (canSend) runPairing(null) }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    if (busy) LoadingPanel("Connecting…")
                    else Button(onClick = { runPairing(null) }, enabled = canSend, modifier = Modifier.fillMaxWidth()) {
                        Text("Open my Coop")
                    }
                }
            }
        }
    }

    val link = scannedLink
    if (link != null && !busy) {
        val dismiss = { scannedLink = null }
        val host = Uri.parse(link).host?.takeIf { it.isNotBlank() }
        AlertDialog(
            onDismissRequest = dismiss,
            title = { Text("Connect to your Coop?") },
            text = {
                Text(
                    if (host != null) "Connect this device to $host with the pairing code your grown-up gave you?"
                    else "Use the pairing code your grown-up gave you to connect this device.",
                )
            },
            confirmButton = { TextButton(onClick = { dismiss(); runPairing(link) }) { Text("Connect") } },
            dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } },
        )
    }
}
