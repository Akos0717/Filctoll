package hu.filctoll.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import hu.filctoll.data.Attendance
import hu.filctoll.data.Detection
import hu.filctoll.data.Session
import hu.filctoll.ui.theme.AbsentColor
import hu.filctoll.ui.theme.ExcusedColor
import hu.filctoll.ui.theme.NeutralColor
import hu.filctoll.ui.theme.PresentColor
import hu.filctoll.ui.theme.WarningColor
import hu.filctoll.util.Format

data class StatusLook(val label: String, val color: Color, val confirmed: Boolean)

fun statusOf(s: Session, now: Long): StatusLook = when (s.confirmed) {
    Attendance.PRESENT -> StatusLook("Jelen", PresentColor, true)
    Attendance.ABSENT -> StatusLook("Hiányzás", AbsentColor, true)
    Attendance.EXCUSED -> StatusLook("Igazolt", ExcusedColor, true)
    Attendance.CANCELLED -> StatusLook("Elmaradt", NeutralColor, true)
    null -> when {
        now < s.begin -> StatusLook("Hamarosan", NeutralColor, false)
        s.detection == Detection.PENDING && now < s.end -> StatusLook("Folyamatban", ExcusedColor, false)
        s.detection == Detection.PENDING -> StatusLook("Kiértékelés…", NeutralColor, false)
        s.isBackfilled -> StatusLook("Jelöletlen", WarningColor, false)
        s.detection == Detection.PRESENT -> StatusLook("Jelen?", PresentColor, false)
        s.detection == Detection.ABSENT -> StatusLook("Hiányzás?", AbsentColor, false)
        else -> StatusLook("Ismeretlen", WarningColor, false)
    }
}

fun attendanceLabel(a: Attendance): String = when (a) {
    Attendance.PRESENT -> "Jelen voltam"
    Attendance.ABSENT -> "Hiányoztam"
    Attendance.EXCUSED -> "Igazolt hiányzás"
    Attendance.CANCELLED -> "Elmaradt az óra (nem számít bele)"
}

fun detectionLabel(d: Detection): String = when (d) {
    Detection.PENDING -> "még nincs kiértékelve"
    Detection.PRESENT -> "jelen"
    Detection.ABSENT -> "hiányzás"
    Detection.UNKNOWN -> "nem eldönthető"
}

@Composable
fun StatusChip(look: StatusLook) {
    // Megerősített: kitöltött; megerősítetlen: csak keret.
    Surface(
        shape = RoundedCornerShape(50),
        color = if (look.confirmed) look.color else Color.Transparent,
        border = if (look.confirmed) null else BorderStroke(1.dp, look.color),
    ) {
        Text(
            look.label,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelMedium,
            color = if (look.confirmed) Color.White else look.color,
        )
    }
}

@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier, action: @Composable (() -> Unit)? = null) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 8.dp, top = 16.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
        )
        action?.invoke()
    }
}

@Composable
fun SessionRow(session: Session, now: Long, showDay: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(session.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val time = if (showDay) Format.dayAndTime(session.begin, session.end)
            else Format.timeRange(session.begin, session.end)
            val subtitle = if (session.location.isNotBlank()) "$time · ${session.location}" else time
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        StatusChip(statusOf(session, now))
    }
}

/** Kártya a még meg nem erősített órákhoz, gyors gombokkal. */
@Composable
fun ConfirmCard(
    session: Session,
    onConfirm: (Attendance) -> Unit,
    onMore: () -> Unit,
) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    session.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                StatusChip(statusOf(session, Long.MAX_VALUE))
            }
            Text(
                Format.dayAndTime(session.begin, session.end) +
                    if (session.location.isNotBlank()) " · ${session.location}" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            session.detectionNote?.takeIf { !session.isBackfilled }?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp))
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalButton(onClick = { onConfirm(Attendance.PRESENT) }) { Text("Ott voltam") }
                OutlinedButton(onClick = { onConfirm(Attendance.ABSENT) }) { Text("Hiányoztam") }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onMore) { Text("Egyéb") }
            }
        }
    }
}

/**
 * Állapot kézi beállítása / javítása, és az óra helyszínének kézi megadása.
 * [onSave] második paramétere az új helyszín, ha módosult (üres: vissza a naptár szerintire), különben null.
 */
@Composable
fun StatusDialog(
    session: Session,
    onDismiss: () -> Unit,
    onSave: (Attendance?, String?) -> Unit,
) {
    var selected by remember(session.id) { mutableStateOf(session.confirmed) }
    var location by remember(session.id) { mutableStateOf(session.location) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(session.title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(Format.dayAndTime(session.begin, session.end), style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = location,
                    onValueChange = { location = it.take(100) },
                    label = { Text("Helyszín (terem vagy cím)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                Text(
                    "Minden héten ugyanebben az időpontban lévő ilyen órára érvényes. " +
                        "Üresen hagyva a naptár szerinti helyszín marad.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "Automatikus felismerés: ${detectionLabel(session.detection)}" +
                        (session.detectionNote?.let { "\n$it" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp, bottom = 8.dp),
                )
                Attendance.entries.forEach { a ->
                    RadioRow(attendanceLabel(a), selected == a) { selected = a }
                }
                RadioRow("Automatikus érték (nincs megerősítve)", selected == null) { selected = null }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(selected, location.trim().takeIf { it != session.location.trim() })
            }) { Text("Mentés") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Mégse") } },
    )
}

@Composable
private fun RadioRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, modifier = Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun EmptyText(text: String) {
    Text(
        text,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
