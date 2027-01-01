package com.lordkriz.vellpix

import android.app.TimePickerDialog
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.lifecycle.Observer
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            var workerStatus by remember { mutableStateOf<String?>(null) }
            var appUpdate by remember { mutableStateOf<AppUpdate?>(null) }
            var updateStatus by remember { mutableStateOf("Checking for app updates…") }
            var installingUpdate by remember { mutableStateOf(false) }
            var automaticChangesEnabled by remember { mutableStateOf(ScheduleManager.automaticChangesEnabled(this)) }
            var scheduleSettings by remember {
                mutableStateOf(ScheduleManager.loadSavedSettings(this, SettingsStore.load(this)))
            }
            val workManager = remember { WorkManager.getInstance(this) }
            LaunchedEffect(Unit) {
                try {
                    appUpdate = withContext(Dispatchers.IO) { AppUpdater.check(this@MainActivity) }
                    updateStatus = appUpdate?.let { "Version ${it.version} is available." } ?: "Vellpix is up to date."
                } catch (_: NoPublishedReleaseException) {
                    updateStatus = "No GitHub release is available yet."
                } catch (_: Exception) {
                    updateStatus = "Couldn't check for app updates."
                }
            }
            DisposableEffect(workManager) {
                val updates = workManager.getWorkInfosForUniqueWorkLiveData(WallpaperWorker.NOW_NAME)
                val observer = Observer<List<WorkInfo>> { jobs ->
                    val job = jobs.lastOrNull() ?: return@Observer
                    workerStatus = when (job.state) {
                        WorkInfo.State.ENQUEUED -> "Wallpaper change queued."
                        WorkInfo.State.RUNNING -> "Downloading and applying wallpaper…"
                        WorkInfo.State.SUCCEEDED -> "Wallpaper changed."
                        WorkInfo.State.FAILED -> job.outputData.getString(WallpaperWorker.ERROR_MESSAGE)
                            ?: "Wallpaper change failed. Check your settings and try again."
                        WorkInfo.State.BLOCKED -> "Wallpaper change is waiting."
                        WorkInfo.State.CANCELLED -> null
                    }
                }
                updates.observe(this@MainActivity, observer)
                onDispose { updates.removeObserver(observer) }
            }
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    VellpixScreen(
                        initial = SettingsStore.load(this),
                        scheduleSettings = scheduleSettings,
                        workerStatus = workerStatus,
                        appUpdate = appUpdate,
                        updateStatus = updateStatus,
                        installingUpdate = installingUpdate,
                        automaticChangesEnabled = automaticChangesEnabled,
                        onUpdate = {
                            appUpdate?.let { update ->
                                installingUpdate = true
                                updateStatus = "Downloading version ${update.version}…"
                                lifecycleScope.launch {
                                    try {
                                        withContext(Dispatchers.IO) { AppUpdater.downloadAndInstall(this@MainActivity, update) }
                                        updateStatus = "Opening Android installer…"
                                    } catch (error: Exception) {
                                        updateStatus = error.message ?: "Couldn't download the update."
                                    } finally {
                                        installingUpdate = false
                                    }
                                }
                            }
                        },
                        onStopAutomaticChanges = {
                            ScheduleManager.stop(this)
                            automaticChangesEnabled = false
                            workerStatus = "Scheduled wallpaper changes stopped."
                        },
                        onSave = { settings ->
                            SettingsStore.save(this, settings)
                            ScheduleManager.scheduleNext(this, settings)
                            automaticChangesEnabled = true
                            scheduleSettings = settings
                        },
                        onChangeNow = { settings ->
                            SettingsStore.save(this, settings)
                            val request = OneTimeWorkRequestBuilder<WallpaperWorker>().build()
                            WorkManager.getInstance(this).enqueueUniqueWork(
                                WallpaperWorker.NOW_NAME,
                                ExistingWorkPolicy.REPLACE,
                                request
                            )
                        }
                    )
                }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun VellpixScreen(
    initial: WallpaperSettings,
    scheduleSettings: WallpaperSettings,
    workerStatus: String?,
    appUpdate: AppUpdate?,
    updateStatus: String,
    installingUpdate: Boolean,
    automaticChangesEnabled: Boolean,
    onUpdate: () -> Unit,
    onStopAutomaticChanges: () -> Unit,
    onSave: (WallpaperSettings) -> Unit,
    onChangeNow: (WallpaperSettings) -> Unit
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val stateHolder = rememberSaveableStateHolder()
    var source by rememberSaveable { mutableStateOf(initial.source) }
    var query by rememberSaveable { mutableStateOf(initial.query) }
    var category by rememberSaveable { mutableStateOf(initial.category) }
    var content by rememberSaveable { mutableStateOf(initial.content) }
    var style by rememberSaveable { mutableStateOf(initial.style) }
    var apiKey by rememberSaveable { mutableStateOf(initial.apiKey) }
    var folderUri by rememberSaveable { mutableStateOf(initial.folderUri) }
    var size by rememberSaveable { mutableStateOf(initial.size.takeIf { it in WallpaperSettings.RESOLUTIONS } ?: "Auto (this device)") }
    var mode by rememberSaveable { mutableStateOf(initial.mode) }
    var interval by rememberSaveable { mutableFloatStateOf(initial.interval.toFloat().coerceIn(1f, 999f)) }
    var timesPerDay by rememberSaveable { mutableFloatStateOf(initial.timesPerDay.toFloat().coerceIn(1f, 24f)) }
    var gapHours by rememberSaveable { mutableFloatStateOf(initial.gapHours.toFloat().coerceIn(1f, 23f)) }
    var monthlyCount by rememberSaveable { mutableFloatStateOf(initial.monthlyCount.toFloat().coerceIn(1f, 28f)) }
    var atHour by rememberSaveable { mutableFloatStateOf(initial.atHour.toFloat()) }
    var atMinute by rememberSaveable { mutableFloatStateOf(initial.atMinute.toFloat()) }
    var daysText by rememberSaveable { mutableStateOf(initial.days) }
    val days = daysText.split(',').filter { it.isNotBlank() }.toSet()
    var localStatus by rememberSaveable { mutableStateOf<String?>(null) }
    var scheduleCycle by remember { mutableIntStateOf(0) }
    val clockMillis by produceState(initialValue = System.currentTimeMillis()) {
        while (true) {
            delay(1_000)
            value = System.currentTimeMillis()
        }
    }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: SecurityException) { }
            folderUri = uri.toString()
            localStatus = "Picture folder selected"
        }
    }

    fun currentSettings() = WallpaperSettings(
        source = source, query = query.trim(), category = category, content = content, style = style,
        apiKey = apiKey.trim(), folderUri = folderUri, size = size,
        mode = mode, interval = interval.toInt().coerceAtLeast(1), timesPerDay = timesPerDay.toInt().coerceIn(1, 24),
        gapHours = gapHours.toInt().coerceIn(1, 23), monthlyCount = monthlyCount.toInt().coerceIn(1, 28),
        atHour = atHour.toInt().coerceIn(0, 23), atMinute = atMinute.toInt().coerceIn(0, 59), days = days.sorted().joinToString(",")
    )

    val timerSettings = scheduleSettings
    val nextChangeAt = remember(timerSettings, automaticChangesEnabled, scheduleCycle) {
        if (automaticChangesEnabled) ScheduleManager.nextChangeAtMillis(timerSettings) else 0L
    }
    LaunchedEffect(nextChangeAt, automaticChangesEnabled) {
        if (automaticChangesEnabled) {
            delay((nextChangeAt - System.currentTimeMillis()).coerceAtLeast(0L))
            delay(1_000)
            scheduleCycle += 1
        }
    }

    val sources = listOf("Wallhaven", "Steam game screenshots", "NASA space", "Picsum photos", "My own folder", "Saved images")
    val categories = listOf("Games", "Movies", "Anime", "Anything")
    val contents = WallpaperSettings.CONTENT_OPTIONS
    val styles = listOf("Any", "IRL (real people)", "Hentai (drawn)")
    val sizes = WallpaperSettings.RESOLUTIONS

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Vellpix", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.weight(1f))
            if (appUpdate != null) {
                IconButton(onClick = onUpdate, enabled = !installingUpdate) {
                    Icon(Icons.Filled.Notifications, contentDescription = "Update available: ${appUpdate.version}")
                }
            }
        }
        TabRow(selectedTabIndex = selectedTab) {
            Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Home") })
            Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Downloaded") })
        }
        androidx.compose.foundation.layout.Box(Modifier.weight(1f).fillMaxWidth()) {
            if (selectedTab == 0) {
                stateHolder.SaveableStateProvider("Home") {
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Text("Set a picture source and schedule for your home screen.", style = MaterialTheme.typography.bodyMedium)
                        val totalSeconds = ((nextChangeAt - clockMillis).coerceAtLeast(0L) / 1_000L)
                        val daysLeft = totalSeconds / 86_400
                        val hoursLeft = totalSeconds / 3_600 % 24
                        val minutesLeft = totalSeconds / 60 % 60
                        val secondsLeft = totalSeconds % 60
                        val countdown = if (daysLeft > 0) {
                            "%dd %02d:%02d:%02d".format(daysLeft, hoursLeft, minutesLeft, secondsLeft)
                        } else "%02d:%02d:%02d".format(hoursLeft, minutesLeft, secondsLeft)
                        val nextChange = if (automaticChangesEnabled) "Next wallpaper change in $countdown" else "Wallpaper changes are stopped."
                        Text(nextChange, style = MaterialTheme.typography.bodyMedium)
                        if (installingUpdate || updateStatus.startsWith("Couldn't") || updateStatus.startsWith("Downloading")) {
                            Text(updateStatus, style = MaterialTheme.typography.bodySmall)
                        }

        Section("Schedule") {
            ChoiceField("Change schedule", mode, WallpaperSettings.MODES) { mode = it }
            when (mode) {
                WallpaperSettings.MODE_MINUTES -> NumberField("Change every (minutes)", interval.toInt(), 1..999) { interval = it.toFloat() }
                WallpaperSettings.MODE_HOURS -> NumberField("Change every (hours)", interval.toInt(), 1..24) { interval = it.toFloat() }
                WallpaperSettings.MODE_DAILY -> {
                    NumberField("Times per day", timesPerDay.toInt(), 1..24) { timesPerDay = it.toFloat() }
                    TimeField(atHour.toInt(), atMinute.toInt()) { h, m -> atHour = h.toFloat(); atMinute = m.toFloat() }
                    if (timesPerDay.toInt() > 1) NumberField("Hours between changes", gapHours.toInt(), 1..23) { gapHours = it.toFloat() }
                    currentSettings().dailyScheduleWarning()?.let { warning ->
                        Text(warning, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    Text("Android may delay background changes to save battery.", style = MaterialTheme.typography.bodySmall)
                }
                WallpaperSettings.MODE_WEEKLY -> {
                    Text("Change on", style = MaterialTheme.typography.labelLarge)
                    listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").chunked(4).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            row.forEach { day ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(checked = day in days, onCheckedChange = { checked -> daysText = (if (checked) days + day else days - day).sorted().joinToString(",") })
                                    Text(day)
                                }
                            }
                        }
                    }
                    TimeField(atHour.toInt(), atMinute.toInt()) { h, m -> atHour = h.toFloat(); atMinute = m.toFloat() }
                }
                WallpaperSettings.MODE_MONTHLY -> {
                    NumberField("Times per month", monthlyCount.toInt(), 1..28) { monthlyCount = it.toFloat() }
                    val daysInMonth = Calendar.getInstance().getActualMaximum(Calendar.DAY_OF_MONTH)
                    val count = monthlyCount.toInt().coerceIn(1, 28)
                    val dates = (0 until count).map { index ->
                        if (count == 1) 1 else 1 + index * (daysInMonth - 1) / (count - 1)
                    }
                    Text("This month: days ${dates.joinToString(", ")} at %02d:%02d. Dates spread across all $daysInMonth days.".format(atHour.toInt(), atMinute.toInt()), style = MaterialTheme.typography.bodySmall)
                    TimeField(atHour.toInt(), atMinute.toInt()) { h, m -> atHour = h.toFloat(); atMinute = m.toFloat() }
                }
            }
            if (mode == WallpaperSettings.MODE_MINUTES || mode == WallpaperSettings.MODE_HOURS) {
                Text("Android may run scheduled changes later to save battery.", style = MaterialTheme.typography.bodySmall)
            }
        }

        Section("Picture source") {
            ChoiceField("Pictures from", source, sources) { source = it }
            when (source) {
                "Wallhaven" -> {
                    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Search (optional)") }, singleLine = true)
                    ChoiceField("Category", category, categories) { category = it }
                    ChoiceField("Content", content, contents) { content = it }
                    val selectedPurities = WallpaperSettings.puritiesFor(content)
                    if (selectedPurities.size > 1) {
                        Text("Selected purity levels rotate across wallpaper changes.", style = MaterialTheme.typography.bodySmall)
                    }
                    if ("001" in selectedPurities && style == "Any" && category != categories[2]) {
                        Text("Any rotates through General, Anime, and People results so real person wallpapers get a turn.", style = MaterialTheme.typography.bodySmall)
                    }
                    if (selectedPurities.any { it != "100" } && category != categories[2]) {
                        ChoiceField(if ("001" in selectedPurities) "NSFW style" else "Image style", style, styles) { style = it }
                    }
                    if (selectedPurities.any { it != "100" }) {
                        val missingKey = apiKey.isBlank()
                        OutlinedTextField(
                            apiKey, { apiKey = it }, Modifier.fillMaxWidth(), label = { Text("Wallhaven API key") },
                            singleLine = true, visualTransformation = PasswordVisualTransformation(), isError = missingKey
                        )
                        if (missingKey) {
                            Text("A Wallhaven API key is required for Sketchy or NSFW images.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Need a key?", style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = { uriHandler.openUri("https://wallhaven.cc/settings/account") }) {
                                Text("Open Wallhaven API settings")
                            }
                        }
                    }
                    ChoiceField("Phone and tablet resolution", size, sizes) { size = it }
                    Text("Portrait presets fit phone screens; landscape presets fit tablets or landscape wallpapers.", style = MaterialTheme.typography.bodySmall)
                }
                "Steam game screenshots" -> OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Game name (blank for a random game)") }, singleLine = true)
                "NASA space" -> OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Search (blank for nebulae)") }, singleLine = true)
                "Picsum photos" -> {
                    ChoiceField("Phone and tablet image size", size, sizes) { size = it }
                    Text("Random photography. No setup or key needed.", style = MaterialTheme.typography.bodySmall)
                }
                "My own folder" -> {
                    OutlinedButton(onClick = { folderPicker.launch(null) }, modifier = Modifier.fillMaxWidth()) { Text("Choose picture folder") }
                    Text(folderUri?.let { Uri.parse(it).lastPathSegment ?: "Folder selected" } ?: "Choose a folder containing pictures.", style = MaterialTheme.typography.bodySmall)
                }
                "Saved images" -> Text("Vellpix will choose from ${DownloadStore.savedImages(context).size} images in your save folder.", style = MaterialTheme.typography.bodySmall)
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Android changes the home screen wallpaper. Scheduled runs can be delayed by battery management.", style = MaterialTheme.typography.bodySmall)
            }
        }
        Button(
            onClick = {
                val settings = currentSettings()
                val problem = settings.validationError() ?: settings.dailyScheduleWarning()
                if (problem != null) localStatus = problem
                else {
                    onSave(settings)
                    onChangeNow(settings)
                    localStatus = null
                }
            }, modifier = Modifier.fillMaxWidth()
        ) { Text("Save schedule & change now") }
        OutlinedButton(
            onClick = {
                val settings = currentSettings()
                val problem = settings.validationError()
                if (problem != null) localStatus = problem
                else { onChangeNow(settings); localStatus = null }
            }, enabled = automaticChangesEnabled, modifier = Modifier.fillMaxWidth()
        ) { Text("Change now") }
        OutlinedButton(
            onClick = onStopAutomaticChanges,
            enabled = automaticChangesEnabled,
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (automaticChangesEnabled) "Stop wallpaper changes" else "Wallpaper changes stopped") }
        Text(localStatus ?: workerStatus ?: "Ready", style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(8.dp))
                    }
                }
            } else {
                stateHolder.SaveableStateProvider("Downloaded") { DownloadedScreen() }
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            content()
        }
    }
}

@Composable
private fun ChoiceField(label: String, selected: String, options: List<String>, onChange: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        androidx.compose.foundation.layout.Box {
            OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
                Text(selected, modifier = Modifier.weight(1f))
                Text("⌄")
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                options.forEach { option ->
                    DropdownMenuItem(text = { Text(option) }, onClick = { onChange(option); expanded = false })
                }
            }
        }
    }
}

@Composable
private fun NumberField(label: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    var input by remember(label, range) { mutableStateOf(value.toString()) }
    val focusManager = LocalFocusManager.current
    OutlinedTextField(
        value = input,
        onValueChange = { newText ->
            if (newText.all(Char::isDigit)) {
                input = newText
                val entered = newText.toIntOrNull()
                if (entered != null && entered in range) onChange(entered)
            }
        },
        modifier = Modifier.fillMaxWidth().onFocusChanged { focus ->
            if (!focus.isFocused) {
                val entered = input.toIntOrNull()
                if (entered == null || entered !in range) input = value.toString()
                else { input = entered.toString(); onChange(entered) }
            }
        },
        label = { Text(label) },
        supportingText = { Text("Enter ${range.first}–${range.last}") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() })
    )
}

@Composable
private fun TimeField(hour: Int, minute: Int, onChange: (Int, Int) -> Unit) {
    val context = LocalContext.current
    OutlinedButton(
        onClick = { TimePickerDialog(context, { _, h, m -> onChange(h, m) }, hour, minute, true).show() },
        modifier = Modifier.fillMaxWidth()
    ) { Text("Time: %02d:%02d".format(hour, minute)) }
}
