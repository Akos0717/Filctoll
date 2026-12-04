@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package hu.filctoll.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import hu.filctoll.data.Settings

private val dayLabels = listOf("H", "K", "Sze", "Cs", "P", "Szo", "V")

private fun hhmm(min: Int) = "%02d:%02d".format(min / 60, min % 60)

/** Követési idősáv: csak a megadott napokon és időben mér helyet (akkumulátorkímélés). */
@Composable
fun TrackingWindowSection(settings: Settings, vm: MainViewModel) {
    // 0: nincs nyitva, 1: kezdés, 2: vége
    var picking by remember { mutableStateOf(0) }
    fun save(
        enabled: Boolean = settings.windowEnabled,
        from: Int = settings.windowFrom,
        to: Int = settings.windowTo,
        days: Set<Int> = settings.windowDays,
    ) = vm.setTrackingWindow(enabled, from, to, days)

    Row(
        Modifier
            .fillMaxWidth()
            .clickable { save(enabled = !settings.windowEnabled) }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text("Csak egy idősávban kövessen", style = MaterialTheme.typography.bodyLarge)
            Text(
                if (settings.windowEnabled) {
                    "Csak ekkor mér helyet és fut a háttérben. Az ezen kívüli órákat utólag kézzel jelölheted."
                } else {
                    "Pl. csak hétköznap 8 és 18 óra között – azon kívül az app egyáltalán nem fut a háttérben."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = settings.windowEnabled, onCheckedChange = { save(enabled = it) })
    }
    if (!settings.windowEnabled) return

    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { picking = 1 }) { Text(hhmm(settings.windowFrom)) }
            Text("–")
            OutlinedButton(onClick = { picking = 2 }) { Text(hhmm(settings.windowTo)) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            dayLabels.forEachIndexed { i, label ->
                val day = i + 1
                FilterChip(
                    selected = day in settings.windowDays,
                    onClick = {
                        val days = if (day in settings.windowDays) settings.windowDays - day else settings.windowDays + day
                        save(days = days)
                    },
                    label = { Text(label) },
                )
            }
        }
        if (settings.windowDays.isEmpty()) {
            Text(
                "Egy nap sincs kijelölve, így az app most egyik órádat sem követi.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }

    if (picking != 0) {
        val initial = if (picking == 1) settings.windowFrom else settings.windowTo
        val state = rememberTimePickerState(initialHour = initial / 60, initialMinute = initial % 60, is24Hour = true)
        AlertDialog(
            onDismissRequest = { picking = 0 },
            title = { Text(if (picking == 1) "Követés kezdete" else "Követés vége") },
            text = { TimePicker(state = state) },
            confirmButton = {
                TextButton(onClick = {
                    val m = state.hour * 60 + state.minute
                    if (picking == 1) save(from = m) else save(to = m)
                    picking = 0
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { picking = 0 }) { Text("Mégse") } },
        )
    }
}
