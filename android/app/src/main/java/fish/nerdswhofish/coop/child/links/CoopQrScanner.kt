package fish.nerdswhofish.coop.child.links

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import fish.nerdswhofish.coop.child.R

@Composable
fun rememberCoopQrScanner(onCode: (String) -> Unit): () -> Unit {
    val prompt = stringResource(R.string.scan_coop_code)
    val scanner = rememberLauncherForActivityResult(ScanContract()) { result ->
        result.contents?.let(onCode)
    }
    return {
        scanner.launch(
            ScanOptions()
                .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                .setPrompt(prompt)
                .setBeepEnabled(false)
        )
    }
}
