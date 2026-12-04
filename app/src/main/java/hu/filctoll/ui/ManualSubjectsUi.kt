@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package hu.filctoll.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import hu.filctoll.data.CourseType
import hu.filctoll.data.ManualSubject
import hu.filctoll.data.TimetableSlot
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val shortDays = listOf("H", "K", "Sze", "Cs", "P", "Szo", "V")
val longDays = listOf("Hétfő", "Kedd", "Szerda", "Csütörtök", "Péntek", "Szombat", "Vasárnap")

fun minutesText(min: Int) = "%02d:%02d".format(min / 60, min % 60)

private val shortDate = DateTimeFormatter.ofPattern("MMM d.", Locale.forLanguageTag("hu-HU"))

fun intervalText(n: Int) = if (n <= 1) "Hetente" else "$n hetente"

/** Pl. „2 hetente, legközelebb dec. 14.” – hetente ismétlődőnél üres. */
fun recurrenceText(slot: TimetableSlot, today: LocalDate = LocalDate.now()): String {
    if (slot.interval <= 1) return ""
    val next = generateSequence(today) { it.plusDays(1) }.take(7 * slot.interval + 7).firstOrNull { slot.occursOn(it) }
    return intervalText(slot.interval) + (next?.let { ", legközelebb ${shortDate.format(it)}" } ?: "")
}

fun slotText(slot: TimetableSlot) = "${longDays[slot.day - 1]} ${minutesText(slot.from)}–${minutesText(slot.to)}" +
    (if (slot.interval > 1) " · ${intervalText(slot.interval)}" else "") +
    if (slot.location.isNotBlank()) " · ${slot.location}" else ""

/**
 * Kézi tárgy szerkesztése teljes képernyőn: név, hiányzási korlát, típus és a heti órarend.
 * [subject] null: új tárgy.
 */
@Composable
fun SubjectEditorDialog(
    subject: ManualSubject?,
    limit: Int?,
    type: CourseType?,
    /** A többi kézi tárgy neve (ütközés-ellenőrzéshez). */
    takenNames: List<String>,
    onDismiss: () -> Unit,
    onSave: (ManualSubject, Int?, CourseType) -> Unit,
    onDelete: (() -> Unit)?,
) {
    var name by remember { mutableStateOf(subject?.name ?: "") }
    var limitText by remember { mutableStateOf(limit?.toString() ?: "") }
    // null: még nincs kiválasztva, a név alapján ismerjük fel.
    var chosenType by remember { mutableStateOf(type) }
    var slots by remember { mutableStateOf(subject?.slots ?: emptyList()) }
    // -1: nincs nyitva, slots.size: új óra, egyébként a szerkesztett óra indexe.
    var editingSlot by remember { mutableIntStateOf(-1) }
    var confirmDelete by remember { mutableStateOf(false) }
    val effectiveType = chosenType ?: CourseType.detect(name)
    val nameTaken = name.trim().let { n -> takenNames.any { it.equals(n, ignoreCase = true) } }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().imePadding()) {
                TopAppBar(
                    title = { Text(if (subject == null) "Új tárgy" else "Tárgy szerkesztése") },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, contentDescription = "Bezárás") }
                    },
                    actions = {
                        TextButton(enabled = name.isNotBlank() && !nameTaken, onClick = {
                            onSave(
                                ManualSubject(id = subject?.id ?: 0, name = name, slots = slots.sortedWith(slotOrder)),
                                limitText.toIntOrNull(),
                                effectiveType,
                            )
                        }) { Text("Mentés") }
                    },
                )
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                ) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it.take(100) },
                        label = { Text("Tárgy neve") },
                        isError = nameTaken,
                        supportingText = {
                            Text(
                                if (nameTaken) "Már van ilyen nevű saját tárgy."
                                else "Ha egy naptárból jövő tárgy nevét adod meg, a kettő együtt számít."
                            )
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    )
                    OutlinedTextField(
                        value = limitText,
                        onValueChange = { v -> limitText = v.filter { it.isDigit() }.take(3) },
                        label = { Text("Megengedett hiányzás (üres: nincs korlát)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    )
                    Text(
                        "Típus" + if (chosenType == null) " (a név alapján felismerve)" else "",
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
                    )
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        CourseType.entries.forEach { t ->
                            FilterChip(
                                selected = effectiveType == t,
                                onClick = { chosenType = t },
                                label = { Text(t.label) },
                            )
                        }
                    }

                    Text(
                        "Órarend",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 20.dp, bottom = 4.dp),
                    )
                    Text(
                        "Hetente ismétlődő órák. Ezeket az app ugyanúgy követi, mint a naptárból jövő órákat: " +
                            "helyméréssel, ha be van kapcsolva a követés, és a félév már lezajlott óráit kézi jelölésre betölti.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (slots.isEmpty()) {
                        Text(
                            "Még nincs órája – órarend nélkül a tárgy csak a ZH-khoz és a listához látszik.",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    }
                    slots.sortedWith(slotOrder).forEach { slot ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { editingSlot = slots.indexOf(slot) }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(slotText(slot), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                            IconButton(onClick = { slots = slots - slot }) {
                                Icon(Icons.Filled.Delete, contentDescription = "Óra törlése")
                            }
                        }
                        HorizontalDivider()
                    }
                    OutlinedButton(onClick = { editingSlot = slots.size }, modifier = Modifier.padding(top = 8.dp)) {
                        Icon(Icons.Filled.Add, contentDescription = null)
                        Text("Óra hozzáadása", modifier = Modifier.padding(start = 6.dp))
                    }

                    if (onDelete != null) {
                        TextButton(
                            onClick = { confirmDelete = true },
                            modifier = Modifier.padding(top = 24.dp),
                        ) {
                            Text("Tárgy törlése", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    Spacer(Modifier.height(32.dp))
                }
            }
        }

        if (editingSlot >= 0) {
            val existing = slots.getOrNull(editingSlot)
            SlotDialog(
                slot = existing,
                defaultLocation = slots.lastOrNull()?.location ?: "",
                onDismiss = { editingSlot = -1 },
                onSave = { s ->
                    slots = if (existing == null) slots + s else slots.map { if (it === existing) s else it }
                    editingSlot = -1
                },
            )
        }

        if (confirmDelete && onDelete != null) {
            AlertDialog(
                onDismissRequest = { confirmDelete = false },
                title = { Text("Törlöd: ${subject?.name}?") },
                text = {
                    Text(
                        "A tárgy órarendje és az összes órája törlődik a jelölésekkel együtt, " +
                            "így a hiányzásai sem számítanak tovább. A ZH-eredményei is törlődnek."
                    )
                },
                confirmButton = {
                    TextButton(onClick = { confirmDelete = false; onDelete() }) {
                        Text("Törlés", color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Mégse") } },
            )
        }
    }
}

private val slotOrder = compareBy<TimetableSlot>({ it.day }, { it.from })

/** Egy heti óra megadása: nap, kezdés, vége, helyszín. */
@Composable
private fun SlotDialog(
    slot: TimetableSlot?,
    defaultLocation: String,
    onDismiss: () -> Unit,
    onSave: (TimetableSlot) -> Unit,
) {
    var day by remember { mutableIntStateOf(slot?.day ?: 1) }
    var from by remember { mutableIntStateOf(slot?.from ?: 8 * 60 + 15) }
    var to by remember { mutableIntStateOf(slot?.to ?: 10 * 60) }
    var location by remember { mutableStateOf(slot?.location ?: defaultLocation) }
    var interval by remember { mutableIntStateOf(slot?.interval ?: 1) }
    var anchorWeek by remember {
        mutableLongStateOf(slot?.anchorWeek?.takeIf { slot.interval > 1 } ?: TimetableSlot.mondayOf(LocalDate.now()))
    }
    // 0: nincs nyitva, 1: kezdés, 2: vége
    var picking by remember { mutableIntStateOf(0) }
    val valid = from < to

    fun dateInWeek(monday: Long) = LocalDate.ofEpochDay(monday + day - 1)
    // Az első választható hét az, amelyiken a nap még nem múlt el.
    val thisMonday = TimetableSlot.mondayOf(LocalDate.now()).let { m ->
        if (dateInWeek(m).isBefore(LocalDate.now())) m + 7 else m
    }
    val preview = TimetableSlot(0, day, from, to, interval = interval, anchorWeek = anchorWeek)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (slot == null) "Új óra" else "Óra módosítása") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    shortDays.forEachIndexed { i, label ->
                        FilterChip(selected = day == i + 1, onClick = { day = i + 1 }, label = { Text(label) })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { picking = 1 }) { Text(minutesText(from)) }
                    Text("–")
                    OutlinedButton(onClick = { picking = 2 }) { Text(minutesText(to)) }
                }
                if (!valid) {
                    Text(
                        "A kezdés legyen korábban, mint a vége.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Text("Ismétlődés", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (1..4).forEach { n ->
                        FilterChip(
                            selected = interval == n,
                            onClick = { interval = n },
                            label = { Text(intervalText(n)) },
                        )
                    }
                }
                if (interval > 1) {
                    // Az ismétlődés „fázisa”: melyik héten van legközelebb.
                    Text("Melyik héten van legközelebb?", style = MaterialTheme.typography.bodySmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        (0 until interval).forEach { k ->
                            val monday = thisMonday + 7L * k
                            FilterChip(
                                selected = Math.floorMod((monday - anchorWeek) / 7, interval.toLong()) == 0L,
                                onClick = { anchorWeek = monday },
                                label = { Text(shortDate.format(dateInWeek(monday))) },
                            )
                        }
                    }
                    val next = generateSequence(LocalDate.now()) { it.plusDays(1) }
                        .take(7 * interval * 3 + 7)
                        .filter { preview.occursOn(it) }
                        .take(3)
                        .joinToString(", ") { shortDate.format(it) }
                    Text(
                        "Következő alkalmak: $next …",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedTextField(
                    value = location,
                    onValueChange = { location = it.take(100) },
                    label = { Text("Helyszín (pl. terem vagy cím)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "A helyszín alapján méri az app a jelenlétet. Üresen az alapértelmezett helyszínt használja.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    onSave(
                        TimetableSlot(
                            id = slot?.id ?: 0, day = day, from = from, to = to, location = location.trim(),
                            interval = interval,
                            anchorWeek = if (interval > 1) anchorWeek else 0,
                        )
                    )
                },
            ) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Mégse") } },
    )

    if (picking != 0) {
        val initial = if (picking == 1) from else to
        val state = rememberTimePickerState(initialHour = initial / 60, initialMinute = initial % 60, is24Hour = true)
        AlertDialog(
            onDismissRequest = { picking = 0 },
            title = { Text(if (picking == 1) "Kezdés" else "Vége") },
            text = { TimePicker(state = state) },
            confirmButton = {
                TextButton(onClick = {
                    val m = state.hour * 60 + state.minute
                    if (picking == 1) {
                        // A kezdés módosításakor az óra hossza marad.
                        val length = to - from
                        from = m
                        if (length > 0) to = minOf(m + length, 24 * 60 - 1)
                    } else {
                        to = m
                    }
                    picking = 0
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { picking = 0 }) { Text("Mégse") } },
        )
    }
}

/** A kézi órarend heti nézete. Egy órára koppintva a tárgya nyílik meg szerkesztésre. */
@Composable
fun TimetableWeek(subjects: List<ManualSubject>, onOpen: (ManualSubject) -> Unit) {
    val entries = subjects.flatMap { s -> s.slots.map { s to it } }
    if (entries.isEmpty()) {
        EmptyText(
            "Itt kézzel is összeállíthatod az órarendedet. Vegyél fel egy tárgyat az „Új tárgy” gombbal, " +
                "és add meg, melyik napon, hánytól hányig van. Az app ezeket az órákat is követi."
        )
        return
    }
    for (day in 1..7) {
        val list = entries.filter { it.second.day == day }.sortedBy { it.second.from }
        if (list.isEmpty()) continue
        SectionHeader(longDays[day - 1])
        list.forEach { (subject, slot) ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onOpen(subject) }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "${minutesText(slot.from)}–${minutesText(slot.to)}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(end = 12.dp),
                )
                Column(Modifier.weight(1f)) {
                    Text(subject.name, style = MaterialTheme.typography.bodyLarge)
                    val details = listOf(slot.location, recurrenceText(slot)).filter { it.isNotBlank() }
                    if (details.isNotEmpty()) {
                        Text(
                            details.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
    val withoutSlots = subjects.filter { it.slots.isEmpty() }
    if (withoutSlots.isNotEmpty()) {
        SectionHeader("Órarend nélkül")
        withoutSlots.forEach { s ->
            Text(
                s.name,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpen(s) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
    }
}
