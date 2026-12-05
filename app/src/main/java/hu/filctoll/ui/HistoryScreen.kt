package hu.filctoll.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import hu.filctoll.data.Attendance
import hu.filctoll.data.Session
import hu.filctoll.util.Format

private enum class HistoryFilter(val label: String) {
    All("Mind"),
    Absences("Hiányzások"),
    Unconfirmed("Megerősítetlen"),
}

@Composable
fun HistoryScreen(vm: MainViewModel) {
    val sessions by vm.sessions.collectAsStateWithLifecycle()
    val now by vm.now.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf(HistoryFilter.All) }
    var editing by remember { mutableStateOf<Session?>(null) }

    val visible = sessions
        .filter { it.begin <= now }
        .filter {
            when (filter) {
                HistoryFilter.All -> true
                HistoryFilter.Absences -> it.effective == Attendance.ABSENT || it.effective == Attendance.EXCUSED
                HistoryFilter.Unconfirmed -> it.needsConfirmation
            }
        }
        .sortedByDescending { it.begin }
    val byDay = visible.groupBy { Format.localDate(it.begin) }
    val backfilled = sessions.count { it.isBackfilled && it.confirmed == null }
    var confirmingAll by remember { mutableStateOf(false) }

    LazyColumn(Modifier.fillMaxSize()) {
        if (backfilled > 0) {
            item {
                Card(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            "$backfilled korábbi óra jelöletlen",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            "Ezeket a félév elejéig visszamenőleg töltöttem be a naptárból. Helyadat nincs róluk, " +
                                "ezért jelöld meg őket egyenként, vagy jelöld mindet jelenlétnek, és utána " +
                                "csak a hiányzásokat állítsd át.",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
                        )
                        FilledTonalButton(onClick = { confirmingAll = true }) { Text("Mind: ott voltam") }
                    }
                }
            }
        }
        item {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HistoryFilter.entries.forEach { f ->
                    FilterChip(
                        selected = filter == f,
                        onClick = { filter = f },
                        label = { Text(f.label) },
                    )
                }
            }
        }
        if (visible.isEmpty()) {
            item { EmptyText("Nincs megjeleníthető óra.") }
        }
        byDay.forEach { (_, list) ->
            item(key = "h${list.first().begin}") { SectionHeader(Format.day(list.first().begin)) }
            items(list, key = { it.id }) { s ->
                if (s.isBackfilled && s.confirmed == null) {
                    // Gyors jelölés egy koppintással.
                    ConfirmCard(
                        session = s,
                        onConfirm = { vm.confirm(s.id, it) },
                        onMore = { editing = s },
                    )
                } else {
                    SessionRow(s, now, showDay = false) { editing = s }
                    HorizontalDivider(Modifier.padding(start = 16.dp))
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }

    if (confirmingAll) {
        AlertDialog(
            onDismissRequest = { confirmingAll = false },
            title = { Text("Mind jelenlét?") },
            text = {
                Text(
                    "A $backfilled jelöletlen korábbi óra mind „Jelen voltam” lesz. " +
                        "Utána bármelyiket átállíthatod, ha koppintasz rá."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.confirmAllBackfilled(Attendance.PRESENT)
                    confirmingAll = false
                }) { Text("Igen") }
            },
            dismissButton = { TextButton(onClick = { confirmingAll = false }) { Text("Mégse") } },
        )
    }

    editing?.let { s ->
        StatusDialog(
            session = s,
            onDismiss = { editing = null },
            onSave = { attendance, location ->
                vm.saveSession(s, attendance, location)
                editing = null
            },
        )
    }
}
