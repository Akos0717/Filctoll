package hu.filctoll.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import hu.filctoll.data.Attendance
import hu.filctoll.data.Session
import hu.filctoll.util.Format
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

private val hu: Locale = Locale.forLanguageTag("hu-HU")
private val monthTitle = DateTimeFormatter.ofPattern("yyyy. LLLL", hu)
private val weekdays = listOf("H", "K", "Sze", "Cs", "P", "Szo", "V")

/** Havi naptárnézet: minden napon színes pöttyök az órák állapotával, alatta a kiválasztott nap órái. */
@Composable
fun CalendarScreen(vm: MainViewModel) {
    val sessions by vm.sessions.collectAsStateWithLifecycle()
    val now by vm.now.collectAsStateWithLifecycle()
    val today = Format.localDate(now)
    // A LocalDate/YearMonth nem menthető közvetlenül, ezért epoch-napként / hónapindexként tároljuk.
    var selectedDay by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }
    var monthIndex by rememberSaveable { mutableIntStateOf(today.year * 12 + today.monthValue - 1) }
    var editing by remember { mutableStateOf<Session?>(null) }

    val month = YearMonth.of(monthIndex / 12, monthIndex % 12 + 1)
    val selected = LocalDate.ofEpochDay(selectedDay)
    val byDay = remember(sessions) { sessions.groupBy { Format.localDate(it.begin) } }
    val monthSessions = sessions.filter { YearMonth.from(Format.localDate(it.begin)) == month }
    val dayList = byDay[selected].orEmpty().sortedBy { it.begin }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { monthIndex-- }) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Előző hónap")
                }
                Text(
                    monthTitle.format(month.atDay(1)).replaceFirstChar { it.titlecase(hu) },
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { monthIndex++ }) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Következő hónap")
                }
            }
        }
        item { MonthSummary(monthSessions, now) }
        item {
            MonthGrid(
                month = month,
                today = today,
                selected = selected,
                byDay = byDay,
                now = now,
                onSelect = { selectedDay = it.toEpochDay() },
            )
        }
        item {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    Format.day(Format.startOfDay(selected)).replaceFirstChar { it.titlecase(hu) },
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f).padding(top = 12.dp, bottom = 4.dp),
                )
                if (selected != today || month != YearMonth.from(today)) {
                    TextButton(onClick = {
                        selectedDay = today.toEpochDay()
                        monthIndex = today.year * 12 + today.monthValue - 1
                    }) { Text("Ma") }
                }
            }
        }
        if (dayList.isEmpty()) {
            item { EmptyText("Ezen a napon nincs órád.") }
        }
        items(dayList, key = { it.id }) { s ->
            SessionRow(s, now, showDay = false) { editing = s }
            HorizontalDivider(Modifier.padding(start = 16.dp))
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
private fun MonthSummary(list: List<Session>, now: Long) {
    val past = list.filter { it.end <= now && it.effective != Attendance.CANCELLED }
    if (past.isEmpty()) return
    val present = past.count { it.effective == Attendance.PRESENT }
    val absent = past.count { it.effective == Attendance.ABSENT }
    val excused = past.count { it.effective == Attendance.EXCUSED }
    val open = past.count { it.effective == null }
    val parts = buildList {
        add("$present jelen")
        add("$absent hiányzás")
        if (excused > 0) add("$excused igazolt")
        if (open > 0) add("$open jelöletlen")
    }
    Text(
        "Ebben a hónapban: " + parts.joinToString(" · "),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun MonthGrid(
    month: YearMonth,
    today: LocalDate,
    selected: LocalDate,
    byDay: Map<LocalDate, List<Session>>,
    now: Long,
    onSelect: (LocalDate) -> Unit,
) {
    val first = month.atDay(1)
    val offset = first.dayOfWeek.value - 1 // hétfő = 0
    val rows = (offset + month.lengthOfMonth() + 6) / 7

    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        Row(Modifier.fillMaxWidth()) {
            weekdays.forEach {
                Text(
                    it,
                    modifier = Modifier.weight(1f).padding(vertical = 4.dp),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        for (r in 0 until rows) {
            Row(Modifier.fillMaxWidth()) {
                for (c in 0 until 7) {
                    val dayNumber = r * 7 + c - offset + 1
                    Box(Modifier.weight(1f).aspectRatio(0.9f).padding(2.dp)) {
                        if (dayNumber in 1..month.lengthOfMonth()) {
                            val date = month.atDay(dayNumber)
                            DayCell(
                                date = date,
                                isToday = date == today,
                                isSelected = date == selected,
                                sessions = byDay[date].orEmpty().sortedBy { it.begin },
                                now = now,
                                onClick = { onSelect(date) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DayCell(
    date: LocalDate,
    isToday: Boolean,
    isSelected: Boolean,
    sessions: List<Session>,
    now: Long,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(10.dp)
    val bg = if (isSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
    var mod = Modifier.fillMaxSize().clip(shape).background(bg).clickable(onClick = onClick)
    if (isToday) mod = mod.border(BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary), shape)
    Column(mod, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            date.dayOfMonth.toString(),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier.padding(top = 4.dp),
        )
        // Legfeljebb 2×3 pötty, a nap óráinak állapotszínével.
        sessions.take(6).chunked(3).forEach { row ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier.padding(top = 3.dp),
            ) {
                row.forEach { s ->
                    val look = statusOf(s, now)
                    val dotMod = Modifier.size(7.dp).clip(CircleShape)
                    Box(
                        if (look.confirmed) dotMod.background(look.color)
                        else dotMod.border(BorderStroke(1.5.dp, look.color), CircleShape)
                    )
                }
            }
        }
    }
}
