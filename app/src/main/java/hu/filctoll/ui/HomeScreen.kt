package hu.filctoll.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import hu.filctoll.data.Place
import hu.filctoll.data.Session
import hu.filctoll.util.Format
import java.time.LocalDate

@Composable
fun HomeScreen(vm: MainViewModel, onOpenSettings: () -> Unit, onOpenHistory: () -> Unit) {
    val sessions by vm.sessions.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val permissions by vm.permissions.collectAsStateWithLifecycle()
    val places by vm.places.collectAsStateWithLifecycle()
    val now by vm.now.collectAsStateWithLifecycle()
    val feeds by vm.feeds.collectAsStateWithLifecycle()
    val manualSubjects by vm.manualSubjects.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<Session?>(null) }

    val today = LocalDate.now()
    // A visszamenőleg betöltött órákat nem itt, hanem a Naplóban lehet jelölni (sok lehet belőlük).
    val pending = sessions.filter { it.needsConfirmation && !it.isBackfilled }.sortedByDescending { it.begin }
    val backfilled = sessions.count { it.isBackfilled && it.confirmed == null }
    val todays = sessions.filter { Format.localDate(it.begin) == today }.sortedBy { it.begin }
    val upcoming = sessions.filter { it.begin > now && Format.localDate(it.begin) != today }
        .sortedBy { it.begin }
        .take(5)
    val placeByKey = places.associateBy { it.key }
    val defaultPlaceSet = placeByKey[Place.DEFAULT_KEY]?.hasCoordinates == true
    val missingPlace = (todays + upcoming).any { s ->
        s.location.isBlank() || placeByKey[Place.keyFor(s.location)]?.hasCoordinates != true
    }

    // Linkes / fájlból importált vagy kézi órarendhez nem kell naptárengedély.
    val hasTimetable = manualSubjects.any { it.slots.isNotEmpty() }
    val calendarsChosen = settings.calendarIds.isNotEmpty() || feeds.isNotEmpty() || hasTimetable
    val calendarOk = permissions.calendar ||
        ((feeds.isNotEmpty() || hasTimetable) && settings.calendarIds.isEmpty())
    val setupNeeded = !(calendarOk && permissions.location && permissions.backgroundLocation) ||
        !calendarsChosen || !settings.trackingEnabled

    LazyColumn(Modifier.fillMaxSize()) {
        if (setupNeeded) {
            item {
                SetupCard(
                    vm = vm,
                    calendarsChosen = calendarsChosen,
                    trackingEnabled = settings.trackingEnabled,
                    onOpenSettings = onOpenSettings,
                )
            }
        } else if (!permissions.notifications) {
            item { PermissionsPanel(vm, onlyMissing = true, includeBattery = false) }
        }
        if (settings.trackingEnabled && missingPlace && !defaultPlaceSet) {
            item {
                HintCard(
                    "Néhány órádnak nincs ismert helyszíne, ezeknél nem tudom ellenőrizni a jelenlétet. " +
                        "Állíts be alapértelmezett helyszínt (pl. az iskolát), vagy pontosítsd a helyszíneket.",
                    action = "Helyszínek",
                    onAction = onOpenSettings,
                )
            }
        }

        if (backfilled > 0) {
            item {
                HintCard(
                    "A félév eddigi óráiból $backfilled még jelöletlen. Ezekről nincs helyadat, " +
                        "ezért a Naplóban jelöld meg, melyiken voltál ott.",
                    action = "Napló",
                    onAction = onOpenHistory,
                )
            }
        }

        if (pending.isNotEmpty()) {
            item {
                SectionHeader("Megerősítésre vár (${pending.size})") {
                    TextButton(onClick = { vm.acceptAll() }) { Text("Mind elfogadása") }
                }
            }
            items(pending, key = { "p${it.id}" }) { s ->
                ConfirmCard(
                    session = s,
                    onConfirm = { vm.confirm(s.id, it) },
                    onMore = { editing = s },
                )
            }
        }

        item { SectionHeader("Ma") }
        if (todays.isEmpty()) {
            item { EmptyText(if (settings.trackingEnabled) "Ma nincs követett órád." else "A követés ki van kapcsolva.") }
        } else {
            items(todays, key = { "t${it.id}" }) { s ->
                SessionRow(s, now, showDay = false) { editing = s }
            }
        }

        if (upcoming.isNotEmpty()) {
            item { SectionHeader("Közelgő") }
            items(upcoming, key = { "u${it.id}" }) { s ->
                SessionRow(s, now, showDay = true) { editing = s }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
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

@Composable
private fun SetupCard(
    vm: MainViewModel,
    calendarsChosen: Boolean,
    trackingEnabled: Boolean,
    onOpenSettings: () -> Unit,
) {
    Card(
        Modifier.fillMaxWidth().padding(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(Modifier.padding(vertical = 12.dp)) {
            Text(
                "Beállítás",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Text(
                "Az app a naptáradban lévő órák alatt megnézi, hogy a helyszínen vagy-e, " +
                    "és óra után rákérdez, hogy jól gondolta-e.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            PermissionsPanel(vm, onlyMissing = true)
            if (!calendarsChosen) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Add hozzá az órarendet (Neptun-link, .ics fájl, a telefon naptára, " +
                            "vagy kézzel a Tárgyak → Órarend fülön)",
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    FilledTonalButton(onClick = onOpenSettings) { Text("Naptárak") }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Automatikus követés", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Switch(checked = trackingEnabled, onCheckedChange = { vm.setTracking(it) })
            }
        }
    }
}

@Composable
fun HintCard(text: String, action: String? = null, onAction: () -> Unit = {}) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            if (action != null) TextButton(onClick = onAction) { Text(action) }
        }
    }
}
