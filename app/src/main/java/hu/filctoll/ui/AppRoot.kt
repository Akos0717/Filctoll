@file:OptIn(ExperimentalMaterial3Api::class)

package hu.filctoll.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import hu.filctoll.R

/**
 * Az alsó sávban csak a napi használatú négy fül van: a Napló a Naptár fül második nézete,
 * a Beállítások a felső sáv fogaskerekéről nyílik.
 */
private enum class Tab(val label: String, val icon: ImageVector) {
    Home("Áttekintés", Icons.Filled.Home),
    Calendar("Naptár", Icons.Filled.DateRange),
    Subjects("Tárgyak", Icons.AutoMirrored.Filled.List),
    Exams("ZH-k", Icons.Filled.Edit),
}

@Composable
fun AppRoot(vm: MainViewModel) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // A Naptár fülön: 0 = havi nézet, 1 = Napló (lista)
    var calendarMode by rememberSaveable { mutableIntStateOf(0) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val syncing by vm.syncing.collectAsStateWithLifecycle()
    val pcView by vm.pcViewState.collectAsStateWithLifecycle()
    var showPcSheet by rememberSaveable { mutableStateOf(false) }

    LifecycleResumeEffect(Unit) {
        vm.onResume()
        onPauseOrDispose { }
    }
    LaunchedEffect(Unit) {
        vm.messages.collect { snackbar.showSnackbar(it) }
    }
    BackHandler(enabled = showSettings) { showSettings = false }

    val current = Tab.entries[tab]
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        when {
                            showSettings -> "Beállítások"
                            current == Tab.Home -> stringResource(R.string.app_name)
                            else -> current.label
                        }
                    )
                },
                navigationIcon = {
                    if (showSettings) {
                        IconButton(onClick = { showSettings = false }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Vissza")
                        }
                    }
                },
                actions = {
                    IconButton(onClick = {
                        if (!pcView.running) vm.setPcView(true)
                        showPcSheet = true
                    }) {
                        Icon(
                            PcIcon,
                            contentDescription = "Megnézés a PC-n",
                            tint = if (pcView.running) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                        )
                    }
                    if (syncing) {
                        Box(Modifier.padding(12.dp)) { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp) }
                    } else {
                        IconButton(onClick = { vm.syncNow() }) {
                            Icon(Icons.Filled.Refresh, contentDescription = "Szinkronizálás")
                        }
                    }
                    if (!showSettings) {
                        IconButton(onClick = { showSettings = true }) {
                            Icon(Icons.Filled.Settings, contentDescription = "Beállítások")
                        }
                    }
                },
            )
        },
        bottomBar = {
            NavigationBar {
                Tab.entries.forEachIndexed { i, t ->
                    NavigationBarItem(
                        selected = !showSettings && tab == i,
                        onClick = {
                            tab = i
                            showSettings = false
                        },
                        icon = { Icon(t.icon, contentDescription = null) },
                        label = { Text(t.label, maxLines = 1) },
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        if (showPcSheet) PcViewSheet(vm, onDismiss = { showPcSheet = false })
        // Bármelyik fülön feljön, ha egy PC hozzáférést kér a PC-s nézethez.
        pcView.pending.firstOrNull()?.let { device ->
            AlertDialog(
                onDismissRequest = {},
                title = { Text("Hozzáférést kér egy PC") },
                text = {
                    Text(
                        "A(z) ${device.address} című eszköz meg szeretné nyitni a PC-s nézetet. " +
                            "Engedélyezés után látja a hiányzásaidat, és módosíthatja a jelenlétet. " +
                            "Csak akkor engedélyezd, ha te nyitottad meg az oldalt."
                    )
                },
                confirmButton = { TextButton(onClick = { vm.approvePcDevice(device.token) }) { Text("Engedélyezés") } },
                dismissButton = { TextButton(onClick = { vm.rejectPcDevice(device.token) }) { Text("Elutasítás") } },
            )
        }
        Box(Modifier.padding(padding)) {
            if (showSettings) {
                SettingsScreen(vm)
            } else when (current) {
                Tab.Home -> HomeScreen(
                    vm,
                    onOpenSettings = { showSettings = true },
                    onOpenHistory = {
                        tab = Tab.Calendar.ordinal
                        calendarMode = 1
                    },
                )
                Tab.Calendar -> Column {
                    SingleChoiceSegmentedButtonRow(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                    ) {
                        listOf("Hónap", "Napló").forEachIndexed { i, label ->
                            SegmentedButton(
                                selected = calendarMode == i,
                                onClick = { calendarMode = i },
                                shape = SegmentedButtonDefaults.itemShape(i, 2),
                            ) { Text(label) }
                        }
                    }
                    if (calendarMode == 0) CalendarScreen(vm) else HistoryScreen(vm)
                }
                Tab.Subjects -> SubjectsScreen(vm)
                Tab.Exams -> ExamsScreen(vm)
            }
        }
    }
}
