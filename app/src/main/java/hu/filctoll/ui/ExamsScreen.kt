@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package hu.filctoll.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import hu.filctoll.data.ExamResult
import hu.filctoll.data.ManualStore.Companion.formatScore
import hu.filctoll.data.ManualStore.Companion.parseScore
import hu.filctoll.util.Format
import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.roundToInt

private fun percentText(score: Double, max: Double): String =
    if (max > 0) "${(score / max * 100).roundToInt()}%" else "–"

/** ZH-eredmények tárgyanként: elért és maximális pontszám. */
@Composable
fun ExamsScreen(vm: MainViewModel) {
    val exams by vm.exams.collectAsStateWithLifecycle()
    val sessions by vm.sessions.collectAsStateWithLifecycle()
    val manualSubjects by vm.manualSubjects.collectAsStateWithLifecycle()
    // id 0: új ZH
    var editing by remember { mutableStateOf<ExamResult?>(null) }

    val bySubject = remember(exams) {
        exams.groupBy { it.subject }.toSortedMap(String.CASE_INSENSITIVE_ORDER)
            .mapValues { (_, list) -> list.sortedWith(compareBy({ it.date }, { it.id })) }
    }
    val subjectNames = remember(sessions, manualSubjects, exams) {
        (manualSubjects.map { it.name } + sessions.map { it.title } + exams.map { it.subject })
            .distinct().sortedBy { it.lowercase() }
    }
    // Egyetlen tárgyra szűrés; null = mind. Ha a tárgy összes ZH-ját törölted, a szűrő megszűnik.
    var filterSaved by rememberSaveable { mutableStateOf<String?>(null) }
    val filter = filterSaved?.takeIf { it in bySubject }
    val shown = if (filter == null) bySubject else bySubject.filterKeys { it == filter }
    val shownExams = shown.values.flatten()

    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize()) {
            if (bySubject.size > 1) {
                item {
                    SubjectFilter(
                        selected = filter,
                        subjects = bySubject.mapValues { it.value.size },
                        onSelect = { filterSaved = it },
                    )
                }
            }
            if (exams.isEmpty()) {
                item {
                    EmptyText(
                        "Még nem írtál be ZH-eredményt. Az „Új ZH” gombbal add meg, melyik tárgyból, " +
                            "hány pontot értél el és mennyi volt a maximum."
                    )
                }
            } else {
                item {
                    val total = shownExams.sumOf { it.score }
                    val max = shownExams.sumOf { it.maxScore }
                    Text(
                        "${shownExams.size} ZH · összesen ${formatScore(total)} / ${formatScore(max)} pont " +
                            "(${percentText(total, max)})",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
            items(shown.entries.toList(), key = { it.key }) { (subject, list) ->
                ExamSubjectCard(subject, list) { editing = it }
            }
            item { Spacer(Modifier.height(88.dp)) }
        }
        ExtendedFloatingActionButton(
            // Szűrés közben az új ZH tárgya a szűrt tárgy.
            onClick = { editing = ExamResult(id = 0, subject = filter ?: "", name = "", score = 0.0, maxScore = 0.0) },
            icon = { Icon(Icons.Filled.Add, contentDescription = null) },
            text = { Text("Új ZH") },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        )
    }

    editing?.let { e ->
        ExamDialog(
            exam = e,
            subjects = subjectNames,
            existingCount = { s -> exams.count { it.subject == s } },
            onDismiss = { editing = null },
            onSave = {
                vm.saveExam(it)
                editing = null
            },
            onDelete = if (e.id == 0L) null else ({
                vm.deleteExam(e.id)
                editing = null
            }),
        )
    }
}

/** Legördülő lista: egy tárgy kiválasztása, vagy „Minden tárgy”. [subjects]: tárgy → ZH-k száma. */
@Composable
private fun SubjectFilter(selected: String?, subjects: Map<String, Int>, onSelect: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text(
                selected ?: "Minden tárgy",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(Icons.Filled.ArrowDropDown, contentDescription = "Tárgy kiválasztása")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("Minden tárgy (${subjects.values.sum()})") },
                onClick = { onSelect(null); open = false },
                trailingIcon = { if (selected == null) Icon(Icons.Filled.Check, contentDescription = null) },
            )
            subjects.forEach { (s, n) ->
                DropdownMenuItem(
                    text = { Text("$s ($n)", maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    onClick = { onSelect(s); open = false },
                    trailingIcon = { if (selected == s) Icon(Icons.Filled.Check, contentDescription = null) },
                )
            }
        }
    }
}

@Composable
private fun ExamSubjectCard(subject: String, list: List<ExamResult>, onOpen: (ExamResult) -> Unit) {
    val total = list.sumOf { it.score }
    val max = list.sumOf { it.maxScore }
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Column(Modifier.padding(vertical = 12.dp)) {
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    subject,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    percentText(total, max),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (list.size > 1) {
                Text(
                    "Összesen: ${formatScore(total)} / ${formatScore(max)} pont",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            list.forEach { e ->
                HorizontalDivider(Modifier.padding(top = 8.dp))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onOpen(e) }
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(e.name.ifBlank { "ZH" }, style = MaterialTheme.typography.bodyLarge)
                            if (e.date > 0) {
                                Text(
                                    Format.date(e.date),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                "${formatScore(e.score)} / ${formatScore(e.maxScore)}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                percentText(e.score, e.maxScore),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (e.maxScore > 0) {
                        LinearProgressIndicator(
                            progress = { (e.score / e.maxScore).toFloat().coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ExamDialog(
    exam: ExamResult,
    subjects: List<String>,
    existingCount: (String) -> Int,
    onDismiss: () -> Unit,
    onSave: (ExamResult) -> Unit,
    onDelete: (() -> Unit)?,
) {
    val isNew = exam.id == 0L
    var subject by remember { mutableStateOf(exam.subject) }
    var name by remember {
        mutableStateOf(if (isNew && exam.subject.isNotBlank()) "${existingCount(exam.subject) + 1}. ZH" else exam.name)
    }
    var scoreText by remember { mutableStateOf(if (isNew) "" else formatScore(exam.score)) }
    var maxText by remember { mutableStateOf(if (isNew) "" else formatScore(exam.maxScore)) }
    var date by remember { mutableLongStateOf(if (isNew) Format.startOfDay(java.time.LocalDate.now()) else exam.date) }
    var pickingDate by remember { mutableStateOf(false) }
    var nameTouched by remember { mutableStateOf(!isNew) }
    var confirmDelete by remember { mutableStateOf(false) }

    val score = parseScore(scoreText)
    val max = parseScore(maxText)
    val valid = subject.isNotBlank() && score != null && score >= 0 && max != null && max > 0
    val suggestions = subjects.filter { it != subject && it.contains(subject.trim(), ignoreCase = true) }.take(8)

    fun pickSubject(s: String) {
        subject = s
        // Új ZH-nál a nevét a sorszámból javasoljuk (pl. „2. ZH”), amíg kézzel át nem írod.
        if (isNew && !nameTouched) name = "${existingCount(s) + 1}. ZH"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "Új ZH-eredmény" else "ZH-eredmény") },
        text = {
            Column(
                Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = subject,
                    onValueChange = { pickSubject(it.take(100)) },
                    label = { Text("Tárgy") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (suggestions.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        suggestions.forEach { s ->
                            SuggestionChip(onClick = { pickSubject(s) }, label = { Text(s, maxLines = 1) })
                        }
                    }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(60); nameTouched = true },
                    label = { Text("Megnevezés (pl. 1. ZH, pótZH)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = scoreText,
                        onValueChange = { v -> scoreText = v.filter { it.isDigit() || it == ',' || it == '.' }.take(7) },
                        label = { Text("Elért pont") },
                        singleLine = true,
                        isError = scoreText.isNotEmpty() && score == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                    Text("/")
                    OutlinedTextField(
                        value = maxText,
                        onValueChange = { v -> maxText = v.filter { it.isDigit() || it == ',' || it == '.' }.take(7) },
                        label = { Text("Max pont") },
                        singleLine = true,
                        isError = maxText.isNotEmpty() && (max == null || max <= 0),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                }
                if (score != null && max != null && max > 0) {
                    Text(
                        "Eredmény: ${percentText(score, max)}" + if (score > max) " (több, mint a maximum)" else "",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Dátum:", modifier = Modifier.padding(end = 8.dp))
                    OutlinedButton(onClick = { pickingDate = true }) {
                        Text(if (date > 0) Format.date(date) else "Nincs megadva")
                    }
                }
                if (onDelete != null) {
                    // Kétlépcsős, hogy egy véletlen koppintás ne töröljön.
                    TextButton(onClick = { if (confirmDelete) onDelete() else confirmDelete = true }) {
                        Text(
                            if (confirmDelete) "Biztosan törlöd? Koppints újra" else "ZH törlése",
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                onSave(
                    exam.copy(
                        subject = subject.trim(),
                        name = name.trim(),
                        score = score!!,
                        maxScore = max!!,
                        date = date,
                    )
                )
            }) { Text("Mentés") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Mégse") } },
    )

    if (pickingDate) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = date.takeIf { it > 0 }?.let {
                // A DatePicker UTC éjfélt vár.
                Format.localDate(it).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
            }
        )
        DatePickerDialog(
            onDismissRequest = { pickingDate = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { utc ->
                        date = Format.startOfDay(Instant.ofEpochMilli(utc).atZone(ZoneOffset.UTC).toLocalDate())
                    }
                    pickingDate = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pickingDate = false }) { Text("Mégse") } },
        ) {
            DatePicker(state = state)
        }
    }
}
