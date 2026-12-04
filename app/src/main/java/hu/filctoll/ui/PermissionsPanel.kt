package hu.filctoll.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import hu.filctoll.ui.theme.PresentColor
import hu.filctoll.ui.theme.WarningColor

/**
 * Engedélyek listája állapottal és "Engedélyezés" gombbal.
 * @param onlyMissing csak a hiányzókat mutatja (kezdőképernyőn).
 * @param includeBattery az (opcionális) akkumulátor-beállítást is mutassa-e.
 */
@Composable
fun PermissionsPanel(vm: MainViewModel, onlyMissing: Boolean, includeBattery: Boolean = true) {
    val context = LocalContext.current
    val state by vm.permissions.collectAsStateWithLifecycle()

    fun afterResult(granted: Boolean, permission: String) {
        vm.refreshPermissions()
        val activity = context as? Activity ?: return
        // Ha végleg elutasítva, a rendszer már nem kérdez – nyissuk meg az app beállításait.
        if (!granted && !ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)) {
            openAppSettings(context)
        }
    }

    val calendarLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        afterResult(it, Manifest.permission.READ_CALENDAR)
        vm.loadCalendars()
    }
    val locationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        afterResult(it.values.any { granted -> granted }, Manifest.permission.ACCESS_FINE_LOCATION)
    }
    val backgroundLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            afterResult(it, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        }
    }
    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            afterResult(it, Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    Column {
        PermissionRow(
            title = "Naptár olvasása",
            description = "Innen tudja az app, mikor és hol van órád.",
            granted = state.calendar,
            visible = !onlyMissing || !state.calendar,
        ) { calendarLauncher.launch(Manifest.permission.READ_CALENDAR) }

        PermissionRow(
            title = "Pontos helymeghatározás",
            description = "Óra közben ellenőrzi, hogy a helyszínen vagy-e.",
            granted = state.fineLocation,
            visible = !onlyMissing || !state.fineLocation,
        ) {
            locationLauncher.launch(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            )
        }

        PermissionRow(
            title = "Helymeghatározás a háttérben",
            description = "Válaszd a „Mindig engedélyezés” lehetőséget, különben csak nyitott appnál működik.",
            granted = state.backgroundLocation,
            visible = !onlyMissing || !state.backgroundLocation,
            enabled = state.location,
        ) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                backgroundLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            }
        }

        PermissionRow(
            title = "Értesítések",
            description = "Óra után itt kérdez rá, hogy jól ismerte-e fel a jelenlétedet.",
            granted = state.notifications,
            visible = !onlyMissing || !state.notifications,
        ) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        PermissionRow(
            title = "Akkumulátor-optimalizálás kikapcsolása",
            description = "Ajánlott: így a rendszer nem halasztja el a méréseket.",
            granted = state.batteryUnrestricted,
            visible = includeBattery && (!onlyMissing || !state.batteryUnrestricted),
        ) { requestBatteryExemption(context) }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    description: String,
    granted: Boolean,
    visible: Boolean,
    enabled: Boolean = true,
    onRequest: () -> Unit,
) {
    if (!visible) return
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (granted) Icons.Filled.CheckCircle else Icons.Filled.Warning,
            contentDescription = null,
            tint = if (granted) PresentColor else WarningColor,
            modifier = Modifier.size(22.dp),
        )
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!granted) {
            FilledTonalButton(onClick = onRequest, enabled = enabled) { Text("Engedélyezés") }
        }
    }
}

private fun openAppSettings(context: Context) {
    context.startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
    )
}

@SuppressLint("BatteryLife")
private fun requestBatteryExemption(context: Context) {
    val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, "package:${context.packageName}".toUri())
    try {
        context.startActivity(direct)
    } catch (e: Exception) {
        context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
    }
}
