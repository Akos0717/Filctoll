@file:OptIn(ExperimentalMaterial3Api::class)

package hu.filctoll.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import hu.filctoll.data.CourseType
import hu.filctoll.data.ManualSubject
import hu.filctoll.ui.theme.AbsentColor
import hu.filctoll.ui.theme.PresentColor
import hu.filctoll.ui.theme.WarningColor
import hu.filctoll.util.Format
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

@Composable
fun SubjectsScreen(vm: MainViewModel) {
    val sessions by vm.sessions.collectAsStateWithLifecycle()
    val limits by vm.limits.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val now by vm.now.collectAsStateWithLifecycle()
    val types by vm.courseTypes.collectAsStateWithLifecycle()
    val manualSubjects by vm.manualSubjects.collectAsStateWithLifecycle()
    var pickingDate by remember { mutableStateOf(false) }
    var editingLimit by remember { mutableStateOf<SubjectStats?>(null) }
    // Kézi tárgy szerkesztése; az id 0 új tárgyat jelent.
    var editingManual by remember { mutableStateOf<ManualSubject?>(null) }
    // A kiválasztott típusok nevei vesszővel elválasztva (mentéshez String); üres = mind.
    var typeFilter by rememberSaveable { mutableStateOf("") }

    val historyFrom = settings.historyFrom(now)
    val manualNames = remember(manualSubjects, settings, types) {
        manualSubjects.map { it.name }.filter { settings.tracksType(types[it] ?: CourseType.detect(it)) }
    }
    val allStats = remember(sessions, limits, historyFrom, now, types, manualNames) {
        MainViewModel.subjectStats(sessions, limits, historyFrom, now, types, manualNames)
    }
    val manualByName = manualSubjects.associateBy { it.name }
    val presentTypes = CourseType.entries.filter { t -> allStats.any { it.type == t } }
    val selectedNames = typeFilter.split(',').filter { it.isNotEmpty() }.toSet()
    val selected = presentTypes.filter { it.name in selectedNames }
    val stats = if (selected.isEmpty()) allStats else allStats.filter { it.type in selected }
    fun toggle(t: CourseType) {
        val names = selected.map { it.name }.toMutableSet()
        if (!names.add(t.name)) names.remove(t.name)
        // Ha minden típus ki van jelölve, az ugyanaz, mint a „Mind”.
        typeFilter = if (names.size == presentTypes.size) "" else names.joinToString(",")
    }

    // 0: tárgyak, 1: napok, 2: kézi órarend
    var mode by rememberSaveable { mutableIntStateOf(0) }
    val byDays = mode == 1
    // A byDays is kulcs: nélküle a Napokra váltáskor a korábbi (üres) eredmény maradt meg.
    val days = remember(byDays, sessions, stats, historyFrom, now) {
        if (byDays) WeekdayStats.compute(sessions, stats, historyFrom, now) else emptyList()
    }

    Box(Modifier.fillMaxSize()) {
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            SingleChoiceSegmentedButtonRow(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                listOf("Tárgyak", "Napok", "Órarend").forEachIndexed { i, label ->
                    SegmentedButton(
                        selected = mode == i,
                        onClick = { mode = i },
                        shape = SegmentedButtonDefaults.itemShape(i, 3),
                    ) { Text(label) }
                }
            }
        }
        if (mode == 2) {
            item {
                Column {
                    TimetableWeek(manualSubjects) { editingManual = it }
                    Spacer(Modifier.height(88.dp))
                }
            }
        } else {
        if (presentTypes.size > 1) {
            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = selected.isEmpty(),
                        onClick = { typeFilter = "" },
                        label = { Text("Mind") },
                    )
                    presentTypes.forEach { t ->
                        FilterChip(
                            selected = t in selected,
                            onClick = { toggle(t) },
                            label = { Text(t.label) },
                        )
                    }
                }
            }
            if (selected.isNotEmpty()) {
                item {
                    Text(
                        "${selected.joinToString(" + ") { it.label }}: ${stats.sumOf { it.absent }} hiányzás, " +
                            "${stats.sumOf { it.present }} jelenlét (${stats.size} kurzus)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }
        }
        item {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (settings.statsFrom > 0) "Számolás kezdete: ${Format.date(settings.statsFrom)}"
                    else "Számolás a félév elejétől: ${Format.date(historyFrom)}",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { pickingDate = true }) { Text("Módosítás") }
            }
        }
        if (stats.isEmpty()) {
            item {
                EmptyText(
                    "Még nincs lezajlott, követett órád. Az óráid itt tárgyanként jelennek meg. " +
                        "Tárgyat kézzel is felvehetsz az „Új tárgy” gombbal."
                )
            }
        }
        if (byDays) {
            items(days, key = { "d${it.day}" }) { d ->
                DayCard(d) { editingLimit = it }
            }
            if (days.isNotEmpty()) {
                item {
                    EmptyText(
                        "Egy tárgy korlátja közös az összes napján: ha pl. hétfőn hiányzol, a keddi maradék is csökken. " +
                            "Korlát nélküli tárgyaknál koppints rá a megadásához."
                    )
                }
            }
        } else {
            items(stats, key = { it.title }) { s ->
                val manual = manualByName[s.title]
                SubjectCard(s, isManual = manual != null) {
                    if (manual != null) editingManual = manual else editingLimit = s
                }
            }
        }
        if (!byDays) item {
            Column {
                EmptyText("Koppints egy tárgyra a megengedett hiányzások számának vagy az óra típusának megadásához.")
                Spacer(Modifier.height(88.dp))
            }
        }
        }
    }
    if (mode != 1) {
        ExtendedFloatingActionButton(
            onClick = { editingManual = ManualSubject(id = 0, name = "") },
            icon = { Icon(Icons.Filled.Add, contentDescription = null) },
            text = { Text("Új tárgy") },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        )
    }
    }

    editingManual?.let { m ->
        val isNew = m.id == 0L
        SubjectEditorDialog(
            subject = m.takeIf { !isNew },
            limit = if (isNew) null else limits[m.name],
            type = if (isNew) null else types[m.name],
            takenNames = manualSubjects.filter { it.id != m.id }.map { it.name },
            onDismiss = { editingManual = null },
            onSave = { subject, limit, type ->
                vm.saveManualSubject(subject, limit, type) { editingManual = null }
            },
            onDelete = if (isNew) null else ({
                vm.deleteManualSubject(m)
                editingManual = null
            }),
        )
    }

    if (pickingDate) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = settings.statsFrom.takeIf { it > 0 }?.let {
                // A DatePicker UTC éjfélt vár.
                Format.localDate(it).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
            }
        )
        DatePickerDialog(
            onDismissRequest = { pickingDate = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { utc ->
                        val date = Instant.ofEpochMilli(utc).atZone(ZoneOffset.UTC).toLocalDate()
                        vm.setStatsFrom(Format.startOfDay(date))
                    }
                    pickingDate = false
                }) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = {
                    vm.setStatsFrom(0)
                    pickingDate = false
                }) { Text("Félév eleje (automatikus)") }
            },
        ) {
            DatePicker(state = state)
        }
    }

    editingLimit?.let { s ->
        LimitDialog(
            subject = s,
            onDismiss = { editingLimit = null },
            onSave = { limit, type ->
                vm.setLimit(s.title, limit)
                vm.setCourseType(s.title, type)
                editingLimit = null
            },
        )
    }
}

@Composable
private fun SubjectCard(s: SubjectStats, isManual: Boolean, onClick: () -> Unit) {
    val limit = s.limit
    val color = when {
        limit == null -> if (s.absent > 0) AbsentColor else PresentColor
        s.secured -> PresentColor
        s.absent > limit -> AbsentColor
        s.absent == limit -> WarningColor
        else -> PresentColor
    }
    Card(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clickable(onClick = onClick)
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(s.title, style = MaterialTheme.typography.titleMedium)
                    Text(
                        s.type.label + if (isManual) " · saját tárgy" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Text(
                    if (limit != null) "${s.absent} / $limit" else "${s.absent}",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = color,
                )
            }
            Text(
                if (limit != null) "hiányzás a megengedett $limit-ből" else "hiányzás",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.End),
            )
            if (limit != null && limit > 0) {
                LinearProgressIndicator(
                    progress = { (s.absent.toFloat() / limit).coerceIn(0f, 1f) },
                    color = color,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                )
            }
            val parts = buildList {
                add("Jelen: ${s.present}")
                if (s.excused > 0) add("Igazolt: ${s.excused}")
                if (s.undecided > 0) add("Ismeretlen: ${s.undecided}")
                add("Összesen: ${s.total}")
            }
            Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
            if (s.unconfirmed > 0) {
                Text(
                    "${s.unconfirmed} óra megerősítésre vár",
                    style = MaterialTheme.typography.bodySmall,
                    color = WarningColor,
                )
            }
            if (s.secured) {
                Text(
                    if (s.upcoming == 0) "✓ Megvan az elegendő jelenlét – teljesítetted a tárgyat."
                    else "✓ Megvan az elegendő jelenlét! A hátralévő ${s.upcoming} órára már nem muszáj bemenned.",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = PresentColor,
                    modifier = Modifier.padding(top = 4.dp),
                )
            } else if (limit != null && s.absent >= limit) {
                Text(
                    if (s.absent > limit) "Túllépted a megengedett hiányzást!" else "Elérted a határt – többet nem hiányozhatsz.",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = color,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

private val dayNames = mapOf(
    DayOfWeek.MONDAY to "Hétfő", DayOfWeek.TUESDAY to "Kedd", DayOfWeek.WEDNESDAY to "Szerda",
    DayOfWeek.THURSDAY to "Csütörtök", DayOfWeek.FRIDAY to "Péntek", DayOfWeek.SATURDAY to "Szombat",
    DayOfWeek.SUNDAY to "Vasárnap",
)
private val hhmm = DateTimeFormatter.ofPattern("HH:mm")

@Composable
private fun remainingColor(r: Int?) = when {
    r == null -> MaterialTheme.colorScheme.onSurfaceVariant
    r < 0 -> AbsentColor
    r == 0 -> WarningColor
    else -> PresentColor
}

@Composable
private fun DayCard(d: DayStats, onCourse: (SubjectStats) -> Unit) {
    val skip = d.skippable
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Column(Modifier.padding(vertical = 12.dp)) {
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    dayNames.getValue(d.day),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (d.allSecured) {
                    Text(
                        "✓",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = PresentColor,
                    )
                } else if (skip != null) {
                    Text(
                        "$skip×",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = if (d.exceeded) AbsentColor else remainingColor(skip),
                    )
                }
            }
            Text(
                when {
                    d.exceeded -> "Valamelyik tárgyból már túllépted a korlátot – ezt a napot nem hagyhatod ki."
                    d.allSecured && d.hasUnlimited ->
                        "A korlátos tárgyakból megvan az elegendő jelenlét. A többinél nincs megadva korlát."
                    d.allSecured -> "Minden tárgyból megvan az elegendő jelenlét – ezt a napot nyugodtan kihagyhatod."
                    skip == null -> "Ezen a napon egyik tárgynak sincs megadva korlát."
                    skip == 0 -> "Ezt a napot már nem hagyhatod ki."
                    else -> "Az egész napot még $skip alkalommal hagyhatod ki."
                } + if (d.upcomingDays > 0) " Még ${d.upcomingDays} ilyen nap van hátra." else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
            )
            d.courses.forEach { c ->
                val r = c.remaining
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onCourse(c.stats) }
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        hhmm.format(c.start),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(end = 10.dp),
                    )
                    Column(Modifier.weight(1f)) {
                        Text(c.stats.title, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            c.stats.type.label + " · ${c.stats.absent} hiányzás" +
                                (c.stats.limit?.let { " / $it" } ?: ""),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        when {
                            c.stats.secured -> "✓ megvan"
                            r == null -> "–"
                            r < 0 -> "túllépve"
                            else -> "még $r"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = if (c.stats.secured) PresentColor else remainingColor(r),
                    )
                }
            }
        }
    }
}

@Composable
private fun LimitDialog(subject: SubjectStats, onDismiss: () -> Unit, onSave: (Int?, CourseType) -> Unit) {
    var text by remember { mutableStateOf(subject.limit?.toString() ?: "") }
    var type by remember { mutableStateOf(subject.type) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(subject.title) },
        text = {
            Column {
                Text("Legfeljebb hány hiányzás megengedett? Hagyd üresen, ha nincs korlát.")
                OutlinedTextField(
                    value = text,
                    onValueChange = { v -> text = v.filter { it.isDigit() }.take(3) },
                    label = { Text("Megengedett hiányzás") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.padding(top = 12.dp),
                )
                Text(
                    "Típus" + if (!subject.typeOverridden) " (automatikusan felismerve)" else "",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
                )
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    CourseType.entries.forEach { t ->
                        FilterChip(selected = type == t, onClick = { type = t }, label = { Text(t.label) })
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(text.toIntOrNull(), type) }) { Text("Mentés") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Mégse") } },
    )
}
