@file:OptIn(ExperimentalMaterial3Api::class)

package hu.filctoll.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import hu.filctoll.ui.theme.WarningColor
import hu.filctoll.util.Format

/** Monitor ikon (a material-icons-core nem tartalmazza). */
val PcIcon: ImageVector by lazy {
    ImageVector.Builder("Pc", 24.dp, 24.dp, 24f, 24f).addPath(
        pathData = addPathNodes(
            "M20,18c1.1,0 1.99,-0.9 1.99,-2L22,6c0,-1.1 -0.9,-2 -2,-2H4c-1.1,0 -2,0.9 -2,2v10" +
                "c0,1.1 0.9,2 2,2H0v2h24v-2h-4zM4,6h16v10H4V6z"
        ),
        fill = SolidColor(Color.Black),
    ).build()
}

/** A „Megnézés a PC-n” panel, a felső sáv PC ikonjáról nyílik. */
@Composable
fun PcViewSheet(vm: MainViewModel, onDismiss: () -> Unit) {
    val state by vm.pcViewState.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Megnézés a PC-n", style = MaterialTheme.typography.titleLarge)
            Text(
                "A hiányzásaidat a PC böngészőjében is láthatod és jelölheted, ha a telefon és a PC ugyanazon a Wi-Fi-n van.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val url = state.url
            if (state.running && url != null) {
                Text("Írd be ezt a címet a PC böngészőjébe:", style = MaterialTheme.typography.bodySmall)
                SelectionContainer {
                    Text(
                        url,
                        style = MaterialTheme.typography.headlineSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { clipboard.setText(AnnotatedString(url)) }) { Text("Cím másolása") }
                    Text(
                        if (state.lastAccess > 0) "Utoljára megnyitva: ${Format.time(state.lastAccess)}" else "Még nem nyitották meg",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    "Egy új PC-t az első megnyitáskor itt a telefonon kell engedélyezned, utána megjegyzi. " +
                        "Amíg a PC-n nyitva van az oldal, 30 másodpercenként frissül; ha 30 percig senki nem nézi, " +
                        "magától kikapcsol.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else if (state.running) {
                Text("Indítás…", style = MaterialTheme.typography.bodySmall)
            }
            state.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = WarningColor) }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (state.running) {
                    FilledTonalButton(onClick = { vm.setPcView(false); onDismiss() }) { Text("Kikapcsolás") }
                } else {
                    FilledTonalButton(onClick = { vm.setPcView(true) }) { Text("Bekapcsolás") }
                }
                if (state.approvedCount > 0) {
                    TextButton(onClick = { vm.forgetPcDevices() }) { Text("PC-k elfelejtése (${state.approvedCount})") }
                }
            }
        }
    }
}
