package hu.filctoll.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import hu.filctoll.calendar.CalendarInfo
import hu.filctoll.calendar.IcsFeed
import hu.filctoll.data.Place
import hu.filctoll.data.PlaceSource
import hu.filctoll.ui.theme.PresentColor
import hu.filctoll.ui.theme.WarningColor
import hu.filctoll.util.Format
import hu.filctoll.update.Updater
import hu.filctoll.util.Permissions
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(vm: MainViewModel) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val calendars by vm.calendars.collectAsStateWithLifecycle()
    val places by vm.places.collectAsStateWithLifecycle()
    val permissions by vm.permissions.collectAsStateWithLifecycle()
    var editingPlace by remember { mutableStateOf<Place?>(null) }
    var keywords by remember(settings.keywordFilter) { mutableStateOf(settings.keywordFilter) }

    val context = LocalContext.current
    var syncPending by remember { mutableStateOf<CalendarInfo?>(null) }
    val writeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val c = syncPending
        syncPending = null
        if (c != null) {
            if (granted) vm.enableCalendarSync(c) else openGoogleCalendar(context)
        }
    }
    fun requestSync(c: CalendarInfo) {
        if (Permissions.hasCalendarWrite(context)) {
            vm.enableCalendarSync(c)
        } else {
            syncPending = c
            writeLauncher.launch(Manifest.permission.WRITE_CALENDAR)
        }
    }

    val defaultPlace = places.firstOrNull { it.isDefault }
    val eventPlaces = places.filter { !it.isDefault }

    LazyColumn(Modifier.fillMaxSize()) {
        item { SectionHeader("Követés") }
        item {
            SwitchRow(
                title = "Automatikus követés",
                description = "Órák alatt helyadatot ellenőriz, óra után megerősítést kér. Kikapcsolva az app " +
                    "nem fut a háttérben; az órákat megnyitáskor tölti be, és kézzel jelölheted őket.",
                checked = settings.trackingEnabled,
                onChange = { vm.setTracking(it) },
            )
        }
        if (settings.trackingEnabled) {
            item { TrackingWindowSection(settings, vm) }
        }
        item {
            SwitchRow(
                title = "Jelenlétről is kérdezzen",
                description = "Alapból csak hiányzásnál és bizonytalan esetben küld értesítést.",
                checked = settings.notifyPresent,
                onChange = { vm.setNotifyPresent(it) },
            )
        }

        item { SectionHeader("Engedélyek") }
        item { PermissionsPanel(vm, onlyMissing = false) }

        item { SectionHeader("Órarend linkről vagy fájlból") }
        item { FeedSection(vm) }

        item { SectionHeader("A telefon naptárai") }
        if (!permissions.calendar) {
            item { EmptyText("A telefon naptáraihoz (pl. Google Naptár) engedélyezd a naptár olvasását. Linkes vagy fájlból importált órarendhez nem kell.") }
        } else if (calendars.isEmpty()) {
            item {
                EmptyText(
                    "Nem található naptár a telefonon. Ha a Google-fiók naptárszinkronja ki van kapcsolva, " +
                        "kapcsold be (Fiókok → Google → Fiók szinkronizálása → Google Naptár), vagy add hozzá " +
                        "az órarendet fent, linkkel vagy fájlból."
                )
            }
            item {
                Row(Modifier.padding(horizontal = 8.dp)) {
                    TextButton(onClick = {
                        runCatching { context.startActivity(Intent(android.provider.Settings.ACTION_SYNC_SETTINGS)) }
                    }) { Text("Fiókszinkron beállításai") }
                    TextButton(onClick = { vm.loadCalendars() }) { Text("Újrakeresés") }
                }
            }
        } else {
            item {
                EmptyText(
                    "Jelöld be az órarendedet tartalmazó naptár(ak)at. Ha a Neptun-naptárat URL-lel adtad " +
                        "hozzá a Google Naptárhoz, kapcsold be a szinkronizálását is – vagy egyszerűbb, ha a " +
                        "linket fent közvetlenül adod hozzá."
                )
            }
            items(calendars, key = { "c${it.id}" }) { c ->
                CalendarRow(
                    calendar = c,
                    selected = c.id in settings.calendarIds,
                    onToggle = { vm.toggleCalendar(c.id) },
                    onEnableSync = { requestSync(c) },
                )
            }
            item {
                Row(Modifier.padding(horizontal = 8.dp)) {
                    TextButton(onClick = { vm.loadCalendars(); vm.syncNow() }) { Text("Naptárak frissítése") }
                }
            }
        }

        item { SectionHeader("Szűrés") }
        item {
            SwitchRow(
                title = "Csak gyakorlat és labor",
                description = "Az előadásokat és az egyéb eseményeket nem követi és nem számolja – csak a " +
                    "gyakorlatok és laborok jelenlétét. Ha egy gyakorlatot tévesen előadásnak ismert fel, kapcsold " +
                    "ki ezt, és a Tárgyak fülön koppintva állítsd át a típusát.",
                checked = settings.onlyPracticeLab,
                onChange = { vm.setOnlyPracticeLab(it) },
            )
        }
        item {
            Column(Modifier.padding(horizontal = 16.dp)) {
                Text(
                    "Ha a naptárban más események is vannak, add meg vesszővel elválasztva, milyen szavakat " +
                        "tartalmazzon az óra neve (pl. „előadás, gyakorlat, labor”). Üresen hagyva minden eseményt követ.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = keywords,
                        onValueChange = { keywords = it },
                        label = { Text("Kulcsszavak") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = { vm.setKeywordFilter(keywords) },
                        enabled = keywords.trim() != settings.keywordFilter,
                    ) { Text("Mentés") }
                }
            }
        }

        item { SectionHeader("Helyszínek") }
        item {
            EmptyText(
                "Az órák helyszínét a naptáresemény „Helyszín” mezőjéből keresi meg – vagy kézzel is megadhatod: " +
                    "koppints egy órára, és írd be a helyszínét (a tárgy minden ugyanilyen órájára érvényes). Ha rosszul találja meg, " +
                    "menj oda, és nyomd meg az „Itt vagyok most” gombot. Az alapértelmezett helyszínt akkor " +
                    "használja, ha egy órának nincs (vagy nem található) helyszíne."
            )
        }
        item {
            PlaceRow(
                place = defaultPlace,
                fallbackLabel = "Alapértelmezett helyszín",
                onClick = { editingPlace = defaultPlace ?: Place(id = -1, key = Place.DEFAULT_KEY, label = "Alapértelmezett helyszín") },
            )
        }
        items(eventPlaces, key = { "pl${it.id}" }) { p ->
            HorizontalDivider(Modifier.padding(start = 52.dp))
            PlaceRow(p, p.label) { editingPlace = p }
        }
        if (eventPlaces.isEmpty()) {
            item { EmptyText("Az órák helyszínei az első szinkronizálás után jelennek meg itt.") }
        }

        item { SectionHeader("Hiányzások mentése") }
        item { BackupSection(vm) }

        item { SectionHeader("Frissítések") }
        item { UpdateSection(vm) }

        item { SectionHeader("Hogyan működik?") }
        item {
            EmptyText(
                "1. A kijelölt naptárakból beolvassa a következő napok óráit.\n" +
                    "2. Óra elején, közepén és végén lekéri a pozíciódat, és geofence-szel figyeli, " +
                    "belépsz-e a helyszín körzetébe.\n" +
                    "3. Óra után eldönti, jelen voltál-e, és értesítésben rákérdez. Ha tévedett, egy " +
                    "koppintással javíthatod – a statisztikában mindig a megerősített érték számít.\n" +
                    "A helyadatok csak a telefonon tárolódnak, és csak a távolság kerül mentésre, a pontos pozíció nem."
            )
            Spacer(Modifier.height(24.dp))
        }
    }

    editingPlace?.let { p ->
        PlaceDialog(
            place = p,
            onDismiss = { editingPlace = null },
            onSetCurrent = {
                vm.setPlaceToCurrentLocation(p.id.takeIf { it > 0 })
                editingPlace = null
            },
            onRadius = { vm.setRadius(p.id, it) },
            onDelete = {
                vm.deletePlace(p.id)
                editingPlace = null
            },
        )
    }
}

@Composable
private fun BackupSection(vm: MainViewModel) {
    val today = java.time.LocalDate.now()
    val jsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> uri?.let { vm.exportBackup(it) } }
    val csvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri -> uri?.let { vm.exportCsv(it) } }
    var importUri by remember { mutableStateOf<Uri?>(null) }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        importUri = uri
    }

    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Text(
            "Exportáld a jelöléseidet egy fájlba (pl. új telefonhoz vagy biztonsági mentésnek), és " +
                "importáld vissza. A táblázat (.csv) Excelben vagy Google Táblázatokban nyitható meg.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilledTonalButton(onClick = { jsonLauncher.launch("filctoll-$today.json") }) { Text("Exportálás") }
            OutlinedButton(onClick = {
                importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
            }) { Text("Importálás") }
        }
        TextButton(onClick = { csvLauncher.launch("hianyzasok-$today.csv") }) { Text("Táblázat exportálása (.csv)") }
    }

    importUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { importUri = null },
            title = { Text("Importálás") },
            text = {
                Text(
                    "A mentésben lévő órák bekerülnek, a meglévő órákon pedig a mentésben szereplő " +
                        "jelölés lesz érvényes. Semmit nem töröl."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.importBackup(uri)
                    importUri = null
                }) { Text("Importálás") }
            },
            dismissButton = { TextButton(onClick = { importUri = null }) { Text("Mégse") } },
        )
    }
}

@Composable
private fun CalendarRow(
    calendar: CalendarInfo,
    selected: Boolean,
    onToggle: () -> Unit,
    onEnableSync: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(horizontal = 16.dp, vertical = 4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(Color(calendar.color or 0xFF000000.toInt()))
            )
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(calendar.name, style = MaterialTheme.typography.bodyLarge)
                val status = when {
                    !calendar.syncEnabled -> "Nincs szinkronizálva a telefonra"
                    calendar.upcomingCount == 0 -> "Nincs esemény a következő ${CalendarInfo.UPCOMING_DAYS} napban"
                    else -> "${calendar.upcomingCount} esemény a következő ${CalendarInfo.UPCOMING_DAYS} napban"
                }
                Text(
                    listOf(calendar.account, status).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (!calendar.syncEnabled || (selected && calendar.upcomingCount == 0)) WarningColor
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Checkbox(checked = selected, onCheckedChange = { onToggle() })
        }
        if (!calendar.syncEnabled) {
            FilledTonalButton(onClick = onEnableSync, modifier = Modifier.padding(start = 26.dp)) {
                Text("Szinkronizálás bekapcsolása")
            }
        }
    }
}

@Composable
private fun FeedSection(vm: MainViewModel) {
    val feeds by vm.feeds.collectAsStateWithLifecycle()
    val counts by vm.feedCounts.collectAsStateWithLifecycle()
    val busy by vm.feedBusy.collectAsStateWithLifecycle()
    var url by remember { mutableStateOf("") }
    var removing by remember { mutableStateOf<IcsFeed?>(null) }
    val fileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.addFeedFile(uri)
    }

    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "Másold be a Neptun naptár-exportjának linkjét (vagy bármilyen iCal-linket, pl. a Google Naptár " +
                "„titkos iCal-címét”), vagy importálj egy letöltött .ics fájlt. Így a telefon naptárszinkronja " +
                "nélkül is működik. A linket az app 6 óránként frissíti.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        feeds.forEach { f ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (f.lastError == null) Icons.Filled.CheckCircle else Icons.Filled.Warning,
                    contentDescription = null,
                    tint = if (f.lastError == null) PresentColor else WarningColor,
                    modifier = Modifier.size(22.dp),
                )
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(f.name, style = MaterialTheme.typography.bodyLarge)
                    val count = counts[f.id]
                    val parts = listOfNotNull(
                        if (f.url == null) "fájlból" else "link",
                        count?.let { "$it óra a következő ${CalendarInfo.UPCOMING_DAYS} napban" },
                        f.lastFetched.takeIf { it > 0 }?.let { "frissítve: ${Format.day(it)} ${Format.time(it)}" },
                    )
                    Text(
                        parts.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    f.lastError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = WarningColor) }
                }
                TextButton(onClick = { removing = f }) { Text("Törlés") }
            }
        }

        OutlinedTextField(
            value = url,
            onValueChange = { url = it },
            label = { Text("Naptár linkje (https:// vagy webcal://)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton(
                onClick = { vm.addFeedUrl(url) { url = "" } },
                enabled = url.isNotBlank() && !busy,
            ) { Text("Hozzáadás") }
            OutlinedButton(
                onClick = { fileLauncher.launch(arrayOf("text/calendar", "text/*", "application/octet-stream")) },
                enabled = !busy,
            ) { Text("Fájl (.ics)") }
            if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        }
        if (feeds.any { it.url != null }) {
            TextButton(onClick = { vm.refreshFeeds() }, enabled = !busy) { Text("Linkek frissítése most") }
        }
    }

    removing?.let { f ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Törlöd: ${f.name}?") },
            text = { Text("A még el nem kezdődött órái eltűnnek; a korábbi jelenléti adatok megmaradnak.") },
            confirmButton = {
                TextButton(onClick = { vm.removeFeed(f.id); removing = null }) { Text("Törlés") }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Mégse") } },
        )
    }
}

@Composable
private fun UpdateSection(vm: MainViewModel) {
    val context = LocalContext.current
    val state by vm.update.collectAsStateWithLifecycle()

    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Jelenlegi verzió: ${state.currentVersion}", style = MaterialTheme.typography.bodyLarge)

        val latest = state.latest
        val progress = state.progress
        when {
            progress != null -> {
                Text("Letöltés… ${(progress * 100).roundToInt()}%", style = MaterialTheme.typography.bodyMedium)
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
            }
            state.updateAvailable && latest != null -> {
                Text("Új verzió érhető el: ${latest.version}", style = MaterialTheme.typography.bodyLarge, color = PresentColor)
                if (latest.notes.isNotBlank()) {
                    Text(
                        latest.notes.take(600),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                FilledTonalButton(onClick = { vm.downloadAndInstall() }, modifier = Modifier.fillMaxWidth()) {
                    Text("Letöltés és telepítés (${Format.megabytes(latest.size)})")
                }
            }
            state.checked && latest != null -> {
                Text("A legfrissebb verziót használod.", style = MaterialTheme.typography.bodyMedium)
            }
        }
        state.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = WarningColor) }

        Row {
            OutlinedButton(onClick = { vm.checkForUpdate() }, enabled = !state.checking && progress == null) {
                Text(if (state.checking) "Keresés…" else "Frissítés keresése")
            }
            TextButton(onClick = {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Updater.RELEASES_URL.toUri())) }
            }) { Text("Kiadások a GitHubon") }
        }
        Text(
            "Naponta magától is ránéz, és szól, ha van újabb verzió.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun openGoogleCalendar(context: Context) {
    val intent = context.packageManager.getLaunchIntentForPackage("com.google.android.calendar")
    runCatching { context.startActivity(intent ?: return) }
}

@Composable
private fun SwitchRow(title: String, description: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

private fun placeStatus(place: Place?): Pair<String, Color> = when {
    place == null || !place.hasCoordinates -> "Nincs beállítva – koppints rá" to WarningColor
    place.source == PlaceSource.MANUAL -> "Kézzel beállítva · ${Format.distance(place.radius)} sugár" to PresentColor
    else -> "Automatikusan: ${place.address ?: "megtalálva"} · ${Format.distance(place.radius)} sugár" to PresentColor
}

@Composable
private fun PlaceRow(place: Place?, fallbackLabel: String, onClick: () -> Unit) {
    val (status, color) = placeStatus(place)
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.LocationOn, contentDescription = null, tint = color, modifier = Modifier.size(24.dp))
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(place?.label ?: fallbackLabel, style = MaterialTheme.typography.bodyLarge)
            Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun PlaceDialog(
    place: Place,
    onDismiss: () -> Unit,
    onSetCurrent: () -> Unit,
    onRadius: (Float) -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    var radius by remember(place.id) { mutableFloatStateOf(place.radius) }
    val exists = place.id > 0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(place.label) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(placeStatus(place).first, style = MaterialTheme.typography.bodySmall)
                FilledTonalButton(onClick = onSetCurrent, modifier = Modifier.fillMaxWidth()) {
                    Text("Itt vagyok most – legyen ez a helyszín")
                }
                if (place.hasCoordinates) {
                    OutlinedButton(
                        onClick = {
                            val uri = "geo:${place.lat},${place.lng}?q=${place.lat},${place.lng}(${Uri.encode(place.label)})".toUri()
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Megnyitás térképen") }
                }
                if (exists) {
                    Text("Sugár: ${radius.roundToInt()} m", style = MaterialTheme.typography.bodyMedium)
                    Slider(
                        value = radius,
                        onValueChange = { radius = (it / 25).roundToInt() * 25f },
                        onValueChangeFinished = { onRadius(radius) },
                        valueRange = 50f..1000f,
                    )
                    Text(
                        "Nagyobb sugár: kevesebb téves hiányzás, de pontatlanabb.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Kész") } },
        dismissButton = {
            if (exists) {
                TextButton(onClick = onDelete) { Text(if (place.isDefault) "Törlés" else "Visszaállítás") }
            }
        },
    )
}
