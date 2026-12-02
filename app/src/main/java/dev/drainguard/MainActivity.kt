package dev.drainguard

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.*
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.drainguard.data.DrainGuardStore
import dev.drainguard.data.MonitorSlot
import dev.drainguard.data.SlotMetric
import dev.drainguard.data.RateReading
import dev.drainguard.data.BatterySample
import dev.drainguard.data.AppSettings
import dev.drainguard.monitor.BatteryMonitorService
import kotlin.math.roundToInt
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class MonitorUiSnapshot(val slots: List<MonitorSlot>, val readings: List<RateReading>, val history: List<BatterySample>, val monitoring: Boolean)

@Composable private fun tr(russian: String, english: String): String = english

class MainActivity : ComponentActivity() {
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    private var configurationImported: (() -> Unit)? = null
    private val importConfiguration = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val imported = uri?.let { document -> runCatching {
            contentResolver.openInputStream(document)?.bufferedReader()?.use { DrainGuardStore(this).importConfiguration(it.readText()) } == true
        }.getOrDefault(false) } ?: false
        Toast.makeText(this, if (imported) "Настройки импортированы" else "Не удалось импортировать файл", Toast.LENGTH_LONG).show()
        if (imported) configurationImported?.invoke()
    }
    fun importConfiguration(onImported: () -> Unit) {
        configurationImported = onImported
        importConfiguration.launch(arrayOf("application/json", "text/plain"))
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        setContent { DrainGuardApp(this) }
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun DrainGuardApp(activity: MainActivity) {
    val store = remember { DrainGuardStore(activity) }
    var readings by remember { mutableStateOf(emptyList<RateReading>()) }
    var history by remember { mutableStateOf(emptyList<BatterySample>()) }
    var historyDays by remember { mutableIntStateOf(1) }
    var slots by remember { mutableStateOf(store.slots()) }
    var enabled by remember { mutableStateOf(isServiceRunning(activity)) }
    var showAdd by remember { mutableStateOf(false) }
    var editingSlot by remember { mutableStateOf<MonitorSlot?>(null) }
    var showThemes by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var appSettings by remember { mutableStateOf(store.settings()) }
    var deletingSlot by remember { mutableStateOf<MonitorSlot?>(null) }
    var showBatteryOptimization by remember { mutableStateOf(!isBatteryOptimizationIgnored(activity)) }
    var themeId by remember { mutableStateOf(store.themeId()) }
    val scope = rememberCoroutineScope()
    val systemTheme = themeId == "system"
    val palette = appPalettes.firstOrNull { it.id == themeId } ?: appPalettes.first()
    val useDarkTheme = if (systemTheme) isSystemInDarkTheme() else palette.isDark
    fun refresh() = scope.launch {
        val selectedDays = historyDays
        val snapshot = withContext(Dispatchers.IO) {
            val currentSlots = store.slots()
            MonitorUiSnapshot(
                slots = currentSlots,
                readings = currentSlots.map { store.rate(it) },
                history = store.samplesSince(System.currentTimeMillis() - selectedDays * 86_400_000L),
                monitoring = isServiceRunning(activity),
            )
        }
        slots = snapshot.slots; readings = snapshot.readings; history = snapshot.history; enabled = snapshot.monitoring
    }
    LaunchedEffect(Unit) {
        while (true) {
            refresh()
            delay(30_000)
        }
    }
    val colors = if (systemTheme && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (useDarkTheme) dynamicDarkColorScheme(activity) else dynamicLightColorScheme(activity)
    } else if (useDarkTheme) darkColorScheme(
        primary = palette.primary, onPrimary = palette.onPrimary,
        secondary = palette.secondary, onSecondary = palette.onSecondary,
        secondaryContainer = palette.container, onSecondaryContainer = palette.onContainer,
        background = Color.Black, surface = Color(0xFF111111), surfaceVariant = palette.surfaceVariant,
        onSurface = Color(0xFFE5EEE8), onSurfaceVariant = Color(0xFFBAC9C0), outline = Color(0xFF829087),
    ) else lightColorScheme(
        primary = palette.primary, onPrimary = palette.onPrimary,
        secondary = palette.secondary, onSecondary = palette.onSecondary,
        secondaryContainer = palette.container, onSecondaryContainer = palette.onContainer,
        background = Color(0xFFFFFBFF), surface = Color(0xFFFFFBFF), surfaceVariant = palette.surfaceVariant,
        onSurface = Color(0xFF1B1B1F), onSurfaceVariant = Color(0xFF45464F), outline = Color(0xFF74747E),
    )
    MaterialTheme(colorScheme = colors) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    title = { Text("Drainly", fontWeight = FontWeight.Bold) },
                    actions = {
                        IconButton(onClick = { showSettings = true }) { Text("⚙", style = MaterialTheme.typography.titleLarge) }
                        AssistChip(
                            onClick = { showThemes = true },
                            label = { Text(if (systemTheme) tr("Как в системе", "System") else palette.name) },
                            leadingIcon = { Box(Modifier.size(10.dp).background(palette.primary, androidx.compose.foundation.shape.CircleShape)) },
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background, titleContentColor = MaterialTheme.colorScheme.onSurface)
                )
            },
        ) { innerPadding ->
            val notificationGranted = Build.VERSION.SDK_INT < 33 || activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(innerPadding).padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
            ) {
                if (!notificationGranted) {
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    tr("Уведомления отключены", "Notifications are off"),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = {
                                    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                        putExtra(Settings.EXTRA_APP_PACKAGE, activity.packageName)
                                    }
                                    activity.startActivity(intent)
                                }) {
                                    Text(tr("Настройки", "Settings"), color = MaterialTheme.colorScheme.onErrorContainer)
                                }
                            }
                        }
                    }
                }
                item { MonitorOverview(enabled, readings.firstOrNull { it.slot.enabled }, history.lastOrNull(), slots.any { it.enabled }, onChange = { on ->
                    store.setMonitoringRequested(on)
                    if (on) activity.startForegroundService(Intent(activity, BatteryMonitorService::class.java)) else activity.stopService(Intent(activity, BatteryMonitorService::class.java))
                    enabled = on; refresh()
                }) }
                item {
                    Column {
                        Text(tr("Слоты контроля", "Monitoring slots"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        Text(tr("Средний расход за каждый выбранный интервал", "Average drain for each selected interval"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                items(readings, key = { it.slot.id }) { reading -> SlotCard(reading, onEdit = { editingSlot = it }, onToggle = { active ->
                    val updated = slots.map { if (it.id == reading.slot.id) it.copy(enabled = active) else it }
                    store.saveSlots(updated)
                    if (updated.none { it.enabled } && isServiceRunning(activity)) { store.setMonitoringRequested(false); activity.stopService(Intent(activity, BatteryMonitorService::class.java)) }
                    refresh()
                }) }
                item { AddSlotCard(onClick = { showAdd = true }) }
                item { HistoryPanel(history, historyDays, onRange = { selected -> historyDays = selected; refresh() }) }
            }
        }
        val slotPendingEdit = editingSlot
        if (showAdd || slotPendingEdit != null) AddSlotDialog(slot = slotPendingEdit, onDismiss = { showAdd = false; editingSlot = null }, onDelete = slotPendingEdit?.let { target -> {
            showAdd = false; editingSlot = null; deletingSlot = target
        } }, onSave = { label, minutes, threshold, alerts, includeCharging, metric, screenOffOnly ->
            val edited = editingSlot
            val updated = MonitorSlot(edited?.id ?: System.currentTimeMillis(), label, minutes, threshold, edited?.enabled ?: true, alerts, includeCharging, metric, screenOffOnly)
            store.saveSlots(if (edited == null) slots + updated else slots.map { if (it.id == edited.id) updated else it })
            showAdd = false; editingSlot = null; refresh()
        })
        if (showThemes) ThemePickerDialog(currentId = themeId, onDismiss = { showThemes = false }, onSelect = { selected ->
            themeId = selected.id; store.saveThemeId(selected.id); showThemes = false
        })
        if (showBatteryOptimization) BatteryOptimizationDialog(onDismiss = { showBatteryOptimization = false }, onOpenSettings = {
            activity.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${activity.packageName}")))
        })
        deletingSlot?.let { slot -> ConfirmDeleteDialog(slot, onDismiss = { deletingSlot = null }, onConfirm = {
            store.saveSlots(slots.filterNot { it.id == slot.id })
            if (slots.count { it.enabled } <= 1 && slot.enabled && isServiceRunning(activity)) { store.setMonitoringRequested(false); activity.stopService(Intent(activity, BatteryMonitorService::class.java)) }
            deletingSlot = null
            refresh()
        }) }
        if (showSettings) SettingsScreen(
            activity = activity,
            store = store,
            initial = appSettings,
            slots = slots,
            readings = readings,
            monitoring = enabled,
            onDismiss = { showSettings = false },
            onTheme = { showThemes = true },
            onImport = { appSettings = store.settings(); themeId = store.themeId(); refresh() },
            onSave = { updated ->
                val restart = isServiceRunning(activity)
                store.saveSettings(updated); appSettings = updated
                if (restart) { activity.stopService(Intent(activity, BatteryMonitorService::class.java)); activity.startForegroundService(Intent(activity, BatteryMonitorService::class.java)) }
                showSettings = false
            },
        )
    }
}

@Composable @OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class) private fun SettingsScreen(
    activity: MainActivity,
    store: DrainGuardStore,
    initial: AppSettings,
    slots: List<MonitorSlot>,
    readings: List<RateReading>,
    monitoring: Boolean,
    onDismiss: () -> Unit,
    onTheme: () -> Unit,
    onImport: () -> Unit,
    onSave: (AppSettings) -> Unit,
) {
    var interval by remember(initial) { mutableIntStateOf(initial.sampleIntervalMinutes) }
    var retention by remember(initial) { mutableIntStateOf(initial.historyRetentionDays) }
    var alerts by remember(initial) { mutableStateOf(initial.globalAlertsEnabled) }
    var cooldown by remember(initial) { mutableIntStateOf(initial.alertCooldownMinutes) }
    var confirmations by remember(initial) { mutableIntStateOf(initial.alertConfirmations) }
    var title by remember(initial) { mutableStateOf(initial.alertTitleTemplate) }
    var message by remember(initial) { mutableStateOf(initial.alertMessageTemplate) }
    var showDiagnosticDetails by remember { mutableStateOf(false) }
    var confirmHistoryClear by remember { mutableStateOf(false) }
    var diagnosticRefresh by remember { mutableIntStateOf(0) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Scaffold(
                topBar = { TopAppBar(title = { Text(tr("Настройки", "Settings"), fontWeight = FontWeight.Bold) }, navigationIcon = { TextButton(onClick = onDismiss) { Text(tr("Назад", "Back")) } }, actions = { TextButton(onClick = { onSave(AppSettings(interval, retention, alerts, cooldown, confirmations, title.ifBlank { "High drain: {value}" }, message.ifBlank { "{slot}: threshold {threshold} exceeded" })) }) { Text(tr("Сохранить", "Save")) } }, colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)) },
                containerColor = MaterialTheme.colorScheme.background,
            ) { padding ->
                LazyColumn(Modifier.fillMaxSize().padding(padding).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(bottom = 28.dp)) {
                    item { SettingsSection(tr("Внешний вид", "Appearance")) { FilledTonalButton(onClick = onTheme) { Text(tr("Выбрать тему", "Choose theme")) } } }
                    item { SettingsSection(tr("Сбор данных", "Data collection")) {
                        Text(tr("Частота измерений", "Sampling interval"), style = MaterialTheme.typography.labelLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(1, 5, 15, 30).forEach { value -> FilterChip(selected = interval == value, onClick = { interval = value }, label = { Text("$value ${tr("мин", "min")}") }) } }
                        Text(tr("История хранится", "History retention"), style = MaterialTheme.typography.labelLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(7, 30, 90).forEach { value -> FilterChip(selected = retention == value, onClick = { retention = value }, label = { Text("$value ${tr("д", "d")}") }) } }
                    } }
                    item { SettingsSection(tr("Уведомления", "Notifications")) {
                        Row(verticalAlignment = Alignment.CenterVertically) { Switch(checked = alerts, onCheckedChange = { alerts = it }); Spacer(Modifier.width(12.dp)); Text(tr("Глобально включить предупреждения", "Enable alerts globally")) }
                        Text(tr("Повтор одного предупреждения", "Repeat the same alert"), style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { listOf(5, 15, 30, 60, 120).forEach { value -> FilterChip(selected = cooldown == value, onClick = { cooldown = value }, label = { Text("$value ${tr("мин", "min")}") }) } }
                        Text(tr("Подтверждений до предупреждения", "Consecutive confirmations before alert"), style = MaterialTheme.typography.labelLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(1, 2, 3).forEach { value -> FilterChip(selected = confirmations == value, onClick = { confirmations = value }, label = { Text(value.toString()) }) } }
                        Text(tr("По умолчанию: 2 — защита от случайного скачка процента батареи.", "Default: 2 — filters random battery-percentage jumps."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } }
                    item { SettingsSection(tr("Текст предупреждения", "Alert text")) {
                        Text(tr("Поддерживаются: {slot}, {value}, {threshold}", "Supported: {slot}, {value}, {threshold}"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        OutlinedTextField(title, { title = it }, label = { Text(tr("Заголовок", "Title")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(message, { message = it }, label = { Text(tr("Текст", "Message")) }, modifier = Modifier.fillMaxWidth(), minLines = 2)
                    } }
                    item { SettingsSection(tr("Экспорт и импорт", "Export and import")) {
                        Text(tr("Экспорт графика создаёт PNG за последние 30 дней. CSV содержит исходные измерения.", "Graph export creates a PNG for the last 30 days. CSV contains raw measurements."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(onClick = { Exporters.chartPng(activity, store.samplesSince(System.currentTimeMillis() - 30L * 86_400_000L)) }) { Text(tr("График PNG", "Graph PNG")) }
                            FilledTonalButton(onClick = { Exporters.historyCsv(activity, store.samplesSince(System.currentTimeMillis() - 30L * 86_400_000L)) }) { Text("CSV") }
                        }
                        Text(tr("Настройки включают слоты, тему и правила уведомлений. История батареи при импорте не изменяется.", "Settings include slots, theme and alert rules. Battery history is not changed on import."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(onClick = { Exporters.configuration(activity, store.exportConfiguration()) }) { Text(tr("Экспорт настроек", "Export settings")) }
                            OutlinedButton(onClick = { activity.importConfiguration(onImport) }) { Text(tr("Импорт настроек", "Import settings")) }
                        }
                    } }
                    item { SettingsSection(tr("Отладка", "Diagnostics")) {
                        val latest = store.latest()
                        val sampleCount = store.samplesSince(System.currentTimeMillis() - 30L * 86_400_000L).size
                        DebugLine(tr("Служба мониторинга", "Monitoring service"), if (monitoring) tr("работает", "running") else tr("остановлена", "stopped"))
                        DebugLine(tr("Автозапуск после перезагрузки", "Restore after reboot"), if (store.monitoringRequested()) tr("включён", "enabled") else tr("выключен", "disabled"))
                        DebugLine(tr("Активные слоты", "Active slots"), "${slots.count { it.enabled }} / ${slots.size}")
                        DebugLine(tr("Последнее измерение", "Latest measurement"), latest?.let { "${timeLabel(it.timestamp)} · ${it.level}% · ${if (it.charging) tr("зарядка", "charging") else tr("без зарядки", "not charging")}" } ?: tr("нет", "none"))
                        DebugLine(tr("Измерений за 30 дней", "Samples in 30 days"), sampleCount.toString())
                        DebugLine(tr("mAh от устройства", "mAh from device"), if (latest?.chargeCounterMah != null) tr("доступны", "available") else tr("недоступны", "unavailable"))
                        DebugLine(tr("Оптимизация батареи", "Battery optimization"), if (isBatteryOptimizationIgnored(activity)) tr("без ограничений", "unrestricted") else tr("может ограничивать", "may restrict"))
                        DebugLine(tr("Устройство", "Device"), "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}")
                        OutlinedButton(onClick = { activity.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${activity.packageName}"))) }) { Text(tr("Открыть настройки батареи", "Open battery settings")) }
                        if (readings.any { it.ratePerHour == null }) Text(tr("Некоторые слоты ещё накапливают данные: расчёт появится после достаточной длины интервала.", "Some slots are still collecting data: a rate appears after enough interval data is available."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } }
                    item { SettingsSection(tr("О приложении", "About")) {
                        Text("Drainly v${BuildConfig.VERSION_NAME} developed by codelulu", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(tr("Drainly помогает замечать аномальный расход аккумулятора по скользящим интервалам. Расчёты и история остаются на устройстве; приложение не собирает и не отправляет телеметрию.", "Drainly spots unusual battery drain using rolling intervals. Calculations and history stay on the device; the app does not collect or send telemetry."), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } }
                    item { DiagnosticsToolsSection(
                        activity = activity,
                        store = store,
                        slots = slots,
                        readings = readings,
                        monitoring = monitoring,
                        sampleIntervalMinutes = interval,
                        expanded = showDiagnosticDetails,
                        refresh = diagnosticRefresh,
                        onToggle = { showDiagnosticDetails = !showDiagnosticDetails },
                        onRefresh = { diagnosticRefresh++ },
                        onClearHistory = { confirmHistoryClear = true },
                    ) }
                }
            }
        }
    }
    if (confirmHistoryClear) AlertDialog(
        onDismissRequest = { confirmHistoryClear = false },
        title = { Text(tr("Очистить историю?", "Clear history?")) },
        text = { Text(tr("Будут удалены только сохранённые измерения батареи. Слоты и настройки останутся без изменений.", "Only stored battery measurements will be deleted. Slots and settings are kept.")) },
        confirmButton = { TextButton(onClick = { store.clearHistory(); store.logEvent("history", "Battery history cleared"); diagnosticRefresh++; confirmHistoryClear = false }) { Text(tr("Очистить", "Clear"), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirmHistoryClear = false }) { Text(tr("Отмена", "Cancel")) } },
    )
}

@Composable private fun DiagnosticsToolsSection(
    activity: MainActivity,
    store: DrainGuardStore,
    slots: List<MonitorSlot>,
    readings: List<RateReading>,
    monitoring: Boolean,
    sampleIntervalMinutes: Int,
    expanded: Boolean,
    refresh: Int,
    onToggle: () -> Unit,
    onRefresh: () -> Unit,
    onClearHistory: () -> Unit,
) {
    val latest = remember(refresh) { store.latest() }
    val count = remember(refresh) { store.sampleCount() }
    val oldest = remember(refresh) { store.oldestSample() }
    val events = remember(refresh) { store.events().takeLast(8).asReversed() }
    val battery = remember(refresh, expanded) { if (expanded) deviceBatteryInfo(activity) else null }
    val notificationGranted = Build.VERSION.SDK_INT < 33 || activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    val testRequestedText = tr("Тестовый замер запрошен", "Test measurement requested")
    val monitoringRequiredText = tr("Сначала включите мониторинг", "Enable monitoring first")
    SettingsSection(tr("Инструменты диагностики", "Diagnostic tools")) {
        Text(tr("Только техническая информация и безопасные проверки. Отчёт не содержит историю батареи.", "Technical status and safe checks only. The report does not include battery history."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = {
                if (monitoring) {
                    activity.startService(Intent(activity, BatteryMonitorService::class.java).setAction(BatteryMonitorService.ACTION_TEST_SAMPLE))
                    Toast.makeText(activity, testRequestedText, Toast.LENGTH_SHORT).show()
                } else Toast.makeText(activity, monitoringRequiredText, Toast.LENGTH_SHORT).show()
                onRefresh()
            }) { Text(tr("Тестовый замер", "Test sample")) }
            OutlinedButton(onClick = {
                NotificationHelper(activity).showDrainAlert("Drain Alert", "Battery is draining 12.0%/hour over the last hour. Now at 80%.")
                Toast.makeText(activity, "Send test notification", Toast.LENGTH_SHORT).show()
                store.logEvent("test", "Test notification sent")
                onRefresh()
            }) { Text("Send test notification") }
        }
        OutlinedButton(onClick = onToggle, modifier = Modifier.fillMaxWidth()) { Text(if (expanded) tr("Скрыть подробности", "Hide details") else tr("Подробности и журнал", "Details and log")) }
        if (expanded) {
            DebugLine(tr("Уведомления", "Notifications"), if (notificationGranted) tr("разрешены", "allowed") else tr("не разрешены", "not allowed"))
            DebugLine(tr("Режим энергосбережения", "Power saver"), if (isPowerSaveMode(activity)) tr("включён", "on") else tr("выключен", "off"))
            DebugLine(tr("Режим Doze", "Doze mode"), if (isDeviceIdleMode(activity)) tr("активен", "active") else tr("не активен", "inactive"))
            DebugLine(tr("Текущий аккумулятор", "Current battery"), battery?.let { "${it.level}% · ${if (it.charging) tr("зарядка", "charging") else tr("разряд", "discharging")}" } ?: tr("недоступно", "unavailable"))
            battery?.let {
                DebugLine(tr("Температура / напряжение", "Temperature / voltage"), "${it.temperatureTenthsC / 10.0}°C · ${it.voltageMv} mV")
                DebugLine(tr("Ток / остаток", "Current / charge"), "${it.currentUa?.div(1000)} mA · ${it.chargeCounterMah ?: "—"} mAh")
            }
            DebugLine(tr("Планировщик", "Scheduler"), if (monitoring) tr("каждые $sampleIntervalMinutes мин", "every $sampleIntervalMinutes min") else tr("не запущен", "not running"))
            DebugLine(tr("Хранилище", "Storage"), "$count ${tr("измерений", "samples")} · ${oldest?.let { timeLabel(it.timestamp).replace("\n", " ") } ?: "—"} — ${latest?.let { timeLabel(it.timestamp).replace("\n", " ") } ?: "—"}")
            Text(tr("Слоты", "Slots"), style = MaterialTheme.typography.labelLarge)
            slots.forEach { slot ->
                val reading = readings.firstOrNull { it.slot.id == slot.id }
                val status = when {
                    !slot.enabled -> tr("выключен", "off")
                    reading?.ratePerHour == null -> tr("копит данные", "collecting data")
                    else -> formatValue(if (slot.metric == SlotMetric.PERCENT) reading.ratePerHour else reading.mahPerHour ?: 0.0, slot.metric)
                }
                DebugLine(slot.label, status)
            }
            if (events.isNotEmpty()) {
                Text(tr("Последние события", "Recent events"), style = MaterialTheme.typography.labelLarge)
                events.forEach { event -> DebugLine(timeLabel(event.timestamp).replace("\n", " "), "${event.type}: ${event.detail}") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { Exporters.diagnosticReport(activity, diagnosticReport(activity, store, slots, monitoring, count, latest, battery)); store.logEvent("export", "Diagnostic report shared"); onRefresh() }) { Text(tr("Экспорт отчёта", "Export report")) }
                OutlinedButton(onClick = onClearHistory) { Text(tr("Очистить историю", "Clear history"), color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

private fun diagnosticReport(activity: MainActivity, store: DrainGuardStore, slots: List<MonitorSlot>, monitoring: Boolean, count: Int, latest: BatterySample?, battery: DeviceBatteryInfo?): String = buildString {
    appendLine("Drainly diagnostic report")
    appendLine("Version: ${BuildConfig.VERSION_NAME}")
    appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}; Android ${Build.VERSION.RELEASE}")
    appendLine("Monitoring: $monitoring; restore after reboot: ${store.monitoringRequested()}")
    appendLine("Notifications allowed: ${Build.VERSION.SDK_INT < 33 || activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED}")
    appendLine("Battery optimization ignored: ${isBatteryOptimizationIgnored(activity)}; power saver: ${isPowerSaveMode(activity)}; doze: ${isDeviceIdleMode(activity)}")
    appendLine("Stored samples: $count; latest: ${latest?.timestamp ?: "none"}")
    appendLine("Live battery: ${battery?.level ?: "unknown"}%; charging=${battery?.charging}; temperature=${battery?.temperatureTenthsC?.div(10.0)}C; voltage=${battery?.voltageMv}mV")
    appendLine("Slots: ${slots.joinToString { "${it.label} (${if (it.enabled) "on" else "off"}, ${it.minutes} min)" }}")
    appendLine("Recent events:")
    store.events().takeLast(12).forEach { appendLine("${it.timestamp} ${it.type}: ${it.detail}") }
}

@Composable private fun SettingsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = { Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold); content() })
    }
}

@Composable private fun DebugLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 16.dp))
    }
}

@Composable private fun AddSlotCard(onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().height(120.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        shape = MaterialTheme.shapes.large,
    ) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text(tr("Новый слот", "New slot"), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(10.dp))
            FilledTonalButton(onClick = onClick) { Text(tr("Добавить слот", "Add slot")) }
        }
    }
}

@Composable private fun BatteryOptimizationDialog(onDismiss: () -> Unit, onOpenSettings: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Разрешить работу в фоне?", "Allow unrestricted background work?")) },
        text = { Text(tr("Drainly не сможет надёжно записывать расход и отправлять предупреждения, если система ограничит его в фоне.", "Drainly cannot reliably record drain or send alerts if the system restricts it in the background.")) },
        confirmButton = { TextButton(onClick = onOpenSettings) { Text(tr("Открыть настройки", "Open settings")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Позже", "Later")) } },
    )
}

@Composable private fun MonitorOverview(enabled: Boolean, primaryReading: RateReading?, latestSample: BatterySample?, hasEnabledSlots: Boolean, onChange: (Boolean) -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        shape = MaterialTheme.shapes.large,
    ) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (enabled) tr("Мониторинг включён", "Monitoring on") else tr("Мониторинг выключен", "Monitoring off"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (enabled) {
                val value = primaryReading?.ratePerHour?.let(::formatPercentPerHour) ?: tr("Собираем данные", "Collecting data")
                Text(value, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
                latestSample?.let { sample -> Text("${sample.level}% · ${String.format(Locale.getDefault(), "%.1f°C", sample.temperatureTenthsC / 10.0)}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer) }
                Text(primaryReading?.mahPerHour?.let(::formatMahPerHour) ?: tr("Текущий средний расход за основной слот", "Current average for the primary slot"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
                OutlinedButton(onClick = { onChange(false) }) { Text(tr("Остановить мониторинг", "Stop monitoring")) }
            } else {
                Text(tr("Запустите сбор, чтобы видеть расход и получать предупреждения о высоком разряде.", "Start collecting data to see drain and receive high-drain alerts."), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
                if (hasEnabledSlots) Button(onClick = { onChange(true) }) { Text(tr("Включить мониторинг", "Start monitoring")) }
                else Text(tr("Добавьте и включите хотя бы один слот, чтобы запустить мониторинг.", "Add and enable at least one slot to start monitoring."), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
            }
        }
    }
}

private enum class HistoryMetric { PERCENT, MAH }

private data class ChartPoint(val timestamp: Long, val value: Float, val charging: Boolean)

@Composable private fun HistoryPanel(samples: List<BatterySample>, days: Int, onRange: (Int) -> Unit) {
    var metric by remember { mutableStateOf(HistoryMetric.PERCENT) }
    val allPoints = remember(samples, metric) {
        if (metric == HistoryMetric.PERCENT) samples.map { ChartPoint(it.timestamp, it.level.toFloat(), it.charging) }
        else samples.mapNotNull { sample -> sample.chargeCounterMah?.toFloat()?.let { ChartPoint(sample.timestamp, it, sample.charging) } }
    }
    val mahAvailable = remember(samples) { samples.count { it.chargeCounterMah != null } >= 2 }
    val points = remember(allPoints) { downsampleForChart(allPoints) }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(tr("История", "History"), fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1 to "24 ${tr("ч", "h")}", 7 to "7 ${tr("д", "d")}", 30 to "30 ${tr("д", "d")}").forEach { (value, label) -> FilterChip(selected = days == value, onClick = { onRange(value) }, label = { Text(label) }) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = metric == HistoryMetric.PERCENT, onClick = { metric = HistoryMetric.PERCENT }, label = { Text(tr("Заряд, %", "Charge, %")) })
                FilterChip(selected = metric == HistoryMetric.MAH, enabled = mahAvailable, onClick = { metric = HistoryMetric.MAH }, label = { Text(tr("Остаток, mAh", "Remaining, mAh")) })
            }
            if (!mahAvailable && metric == HistoryMetric.MAH) metric = HistoryMetric.PERCENT
            val span = samples.lastOrNull()?.timestamp?.minus(samples.firstOrNull()?.timestamp ?: 0L) ?: 0L
            Text(if (points.size < 2) tr("Нужно ещё одно измерение.", "One more sample is needed.") else "${allPoints.size} ${tr("измерений", "samples")} · ${durationLabel((span / 60_000L).toInt())} · ${tr("тонкая линия: зарядка выделена вторичным цветом", "thin line: charging is shown in the secondary color")}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (points.size >= 2) HistoryChart(points, metric)
            else if (!mahAvailable) Text(tr("Данные mAh появятся, когда телефон начнёт отдавать заряд счётчика.", "mAh data appears when the phone exposes its charge counter."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Caps Canvas work while retaining local minima and maxima in every time bucket. */
private fun downsampleForChart(points: List<ChartPoint>, maxPoints: Int = 360): List<ChartPoint> {
    if (points.size <= maxPoints || maxPoints < 4) return points
    val buckets = (maxPoints - 2) / 2
    val result = mutableListOf(points.first())
    for (bucket in 0 until buckets) {
        val from = 1 + bucket * (points.size - 2) / buckets
        val until = 1 + (bucket + 1) * (points.size - 2) / buckets
        val range = points.subList(from, until.coerceAtLeast(from + 1))
        val low = range.minBy { it.value }; val high = range.maxBy { it.value }
        if (low.timestamp <= high.timestamp) { result += low; if (high != low) result += high }
        else { result += high; if (high != low) result += low }
    }
    result += points.last()
    return result
}

@Composable private fun HistoryChart(points: List<ChartPoint>, metric: HistoryMetric) {
    val rawMin = points.minOf { it.value }; val rawMax = points.maxOf { it.value }
    val padding = if (rawMax == rawMin) if (metric == HistoryMetric.PERCENT) 0.5f else 25f else (rawMax - rawMin) * 0.05f
    val min = rawMin - padding; val max = rawMax + padding
    val range = (max - min).takeIf { it > 0f } ?: 1f
    val label = { value: Float -> if (metric == HistoryMetric.PERCENT) String.format(Locale.getDefault(), "%.1f%%", value) else "${value.roundToInt()} mAh" }
    val axisColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.52f)
    val primary = MaterialTheme.colorScheme.primary
    val charging = MaterialTheme.colorScheme.secondary
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().height(176.dp)) {
            Column(Modifier.width(58.dp).fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
                Text(label(max), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(label((max + min) / 2f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(label(min), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Canvas(Modifier.weight(1f).fillMaxHeight().background(Color.Black)) {
                drawRect(Color.Black)
                val start = points.first().timestamp; val end = points.last().timestamp
                fun point(p: ChartPoint): Offset = Offset(
                    ((p.timestamp - start).toFloat() / (end - start).coerceAtLeast(1L)) * size.width,
                    size.height - ((p.value - min) / range) * size.height,
                )
                listOf(0f, .5f, 1f).forEach { ratio -> drawLine(axisColor, Offset(0f, size.height * ratio), Offset(size.width, size.height * ratio), strokeWidth = 1f) }
                listOf(0f, .5f, 1f).forEach { ratio -> drawLine(axisColor, Offset(size.width * ratio, 0f), Offset(size.width * ratio, size.height), strokeWidth = 1f) }
                points.zipWithNext().forEach { (a, b) -> drawLine(if (a.charging) charging else primary, point(a), point(b), strokeWidth = 1f) }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 58.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(timeLabel(points.first().timestamp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(timeLabel((points.first().timestamp + points.last().timestamp) / 2), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(timeLabel(points.last().timestamp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable private fun SlotCard(reading: RateReading, onEdit: (MonitorSlot) -> Unit, onToggle: (Boolean) -> Unit) {
    val slot = reading.slot
    val rate = if (slot.metric == SlotMetric.PERCENT) reading.ratePerHour else reading.mahPerHour
    val secondaryRate = if (slot.metric == SlotMetric.PERCENT) reading.mahPerHour?.let(::formatMahPerHour) else reading.ratePerHour?.let(::formatPercentPerHour)
    val danger = slot.enabled && rate != null && rate >= slot.thresholdPerHour && slot.alertsEnabled
    val alertsStatus = if (slot.alertsEnabled) tr("Уведомления вкл.", "Alerts on") else tr("Уведомления вык.", "Alerts off")
    val chargingStatus = if (slot.includeCharging) tr("На зарядке", "While charging") else tr("Без зарядки", "Excluding charging")
    val screenStatus = if (slot.screenOffOnly) tr("Только экран выключен", "Screen off only") else tr("Любое состояние экрана", "Any screen state")
    val cardColor = when {
        danger -> Color(0xFF472122)
        slot.enabled -> MaterialTheme.colorScheme.surfaceVariant
        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.58f)
    }
    val editDescription = tr("Настроить слот ${slot.label}", "Configure slot ${slot.label}")
    val toggleDescription = tr("Включить или выключить слот ${slot.label}", "Enable or disable slot ${slot.label}")
    Card(modifier = Modifier.fillMaxWidth().semantics { contentDescription = editDescription }.clickable { onEdit(slot) }, colors = CardDefaults.cardColors(containerColor = cardColor)) {
        Column(Modifier.fillMaxWidth().padding(start = 18.dp, top = 14.dp, end = 12.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text(slot.label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(
                        "${durationLabel(slot.minutes)} · ${if (slot.metric == SlotMetric.PERCENT) "%/h" else "mAh/h"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = slot.enabled, onCheckedChange = onToggle, modifier = Modifier.semantics { contentDescription = toggleDescription })
            }

            Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (slot.enabled) rate?.let { formatValue(it, slot.metric) } ?: "—" else tr("Выключен", "Off"),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (danger) Color(0xFFFFB4AB) else MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        secondaryRate ?: if (slot.enabled) tr("Недостаточно данных", "Not enough data") else tr("Слот не участвует в мониторинге", "Slot is excluded from monitoring"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(tr("Порог", "Threshold"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(formatValue(slot.thresholdPerHour, slot.metric), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                }
            }

            Text(
                "$alertsStatus · $chargingStatus · $screenStatus",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
        }
    }
}

@Composable private fun ConfirmDeleteDialog(slot: MonitorSlot, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Удалить слот?", "Delete slot?")) },
        text = { Text(tr("«${slot.label}» и его настройки будут удалены. Записанная история батареи останется в приложении.", "“${slot.label}” and its settings will be removed. Recorded battery history remains in the app.")) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(tr("Удалить", "Delete"), color = Color(0xFFFFB4AB)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Отмена", "Cancel")) } },
    )
}

@Composable private fun AddSlotDialog(slot: MonitorSlot?, onDismiss: () -> Unit, onDelete: (() -> Unit)?, onSave: (String, Int, Double, Boolean, Boolean, SlotMetric, Boolean) -> Unit) {
    val initialMinutes = slot?.minutes ?: 60
    val initialThreshold = slot?.thresholdPerHour ?: 5.0
    var label by remember(slot) { mutableStateOf(slot?.label ?: "New slot") }
    var hours by remember(slot) { mutableIntStateOf((initialMinutes / 60).coerceIn(0, 99)) }
    var minutePart by remember(slot) { mutableIntStateOf((initialMinutes % 60).coerceIn(0, 59)) }
    var thresholdWhole by remember(slot) { mutableIntStateOf(initialThreshold.toInt().coerceIn(0, 100)) }
    var thresholdTenths by remember(slot) { mutableIntStateOf(((initialThreshold * 10).roundToInt() % 10).coerceIn(0, 9)) }
    var alerts by remember(slot) { mutableStateOf(slot?.alertsEnabled ?: true) }
    var includeCharging by remember(slot) { mutableStateOf(slot?.includeCharging ?: false) }
    var screenOffOnly by remember(slot) { mutableStateOf(slot?.screenOffOnly ?: false) }
    var metric by remember(slot) { mutableStateOf(slot?.metric ?: SlotMetric.PERCENT) }
    val fallbackLabel = tr("Слот", "Slot")
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (slot == null) tr("Новый слот", "New slot") else tr("Настроить слот", "Configure slot")) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(label, { label = it }, label = { Text(tr("Название", "Name")) }, singleLine = true)
            Text(tr("Длина слота", "Slot length"), style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                NumberWheel(hours, 0..99, tr("часы", "hours"), Modifier.weight(1f)) { hours = it }
                NumberWheel(minutePart, 0..59, tr("минуты", "minutes"), Modifier.weight(1f)) { minutePart = it }
            }
            Text(if (metric == SlotMetric.PERCENT) tr("Порог, %/ч", "Threshold, %/h") else tr("Порог, mAh/ч", "Threshold, mAh/h"), style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                NumberWheel(thresholdWhole, 0..100, tr("целые", "whole"), Modifier.weight(1f)) { thresholdWhole = it }
                NumberWheel(thresholdTenths, 0..9, tr("десятые", "tenths"), Modifier.weight(1f)) { thresholdTenths = it }
            }
            Text(tr("Основная величина", "Primary metric"), style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = metric == SlotMetric.PERCENT, onClick = { metric = SlotMetric.PERCENT }, label = { Text("%/h") })
                FilterChip(selected = metric == SlotMetric.MAH, onClick = { metric = SlotMetric.MAH }, label = { Text("mAh/h") })
            }
            Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(checked = alerts, onCheckedChange = { alerts = it }); Text(tr("Уведомлять при превышении", "Alert when exceeded")) }
            Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(checked = includeCharging, onCheckedChange = { includeCharging = it }); Text(tr("Учитывать расход при зарядке", "Include drain while charging")) }
            Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(checked = screenOffOnly, onCheckedChange = { screenOffOnly = it }); Text(tr("Активен только при выключенном экране", "Active only while the screen is off")) }
        }
    }, confirmButton = {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            onDelete?.let { delete ->
                Button(
                    onClick = delete,
                    modifier = Modifier.fillMaxWidth().height(40.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
                ) { Text(tr("Удалить слот", "Delete slot")) }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onDismiss) { Text(tr("Отмена", "Cancel")) }
                TextButton(onClick = {
                    val minutes = hours * 60 + minutePart
                    val threshold = thresholdWhole + thresholdTenths / 10.0
                    if (minutes >= 1) onSave(label.ifBlank { fallbackLabel }, minutes, threshold, alerts, includeCharging, metric, screenOffOnly)
                }) { Text(if (slot == null) tr("Добавить", "Add") else tr("Сохранить", "Save")) }
            }
        }
    })
}

@Composable private fun NumberWheel(value: Int, values: IntRange, label: String, modifier: Modifier = Modifier, onValueChange: (Int) -> Unit) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        AndroidView(
            modifier = Modifier.height(104.dp).fillMaxWidth(),
            factory = { context -> android.widget.NumberPicker(context).apply {
                minValue = values.first
                maxValue = values.last
                wrapSelectorWheel = false
                setOnValueChangedListener { _, _, selected -> onValueChange(selected) }
            } },
            update = { picker -> if (picker.value != value) picker.value = value },
        )
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable private fun ThemePickerDialog(currentId: String, onDismiss: () -> Unit, onSelect: (AppPalette) -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(tr("Оформление", "Theme")) }, text = {
        LazyColumn(modifier = Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Text(tr("Выберите палитру или доверьте режим системе", "Choose a palette or follow the system"), style = MaterialTheme.typography.bodySmall) }
            item {
                OutlinedButton(onClick = { onSelect(systemPalette) }, modifier = Modifier.fillMaxWidth()) {
                    Text(tr("Как в системе", "System"), modifier = Modifier.weight(1f)); if (currentId == "system") Text(tr("Выбрано", "Selected"), style = MaterialTheme.typography.labelSmall)
                }
            }
            items(appPalettes, key = { it.id }) { palette ->
                OutlinedButton(
                    onClick = { onSelect(palette) }, modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = if (palette.id == currentId) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                ) {
                    Box(Modifier.size(14.dp).background(palette.primary, androidx.compose.foundation.shape.CircleShape))
                    Spacer(Modifier.width(10.dp))
                    Text(palette.name, modifier = Modifier.weight(1f))
                    if (palette.id == currentId) Text(tr("Выбрано", "Selected"), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text(tr("Готово", "Done")) } })
}

/* Legacy helpers retained only as a patch boundary; the active implementations live in AppUtils, Exporters, and AppTheme.
private fun format(value: Double) = String.format(java.util.Locale.US, "%.1f%%/ч", value)
private fun formatMah(value: Double) = String.format(java.util.Locale.US, "%.0f mAh/ч", value)
private fun formatValue(value: Double, metric: SlotMetric) = if (metric == SlotMetric.PERCENT) format(value) else formatMah(value)
private fun durationLabel(minutes: Int) = if (minutes < 60) "$minutes мин" else if (minutes % 60 == 0) "${minutes / 60} ч" else "${minutes / 60} ч ${minutes % 60} мин"
private fun timeLabel(timestamp: Long) = SimpleDateFormat("dd.MM\nHH:mm", Locale.getDefault()).format(Date(timestamp))
private fun isServiceRunning(context: Context): Boolean = (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getRunningServices(Int.MAX_VALUE).any { it.service.className == BatteryMonitorService::class.java.name }
private fun isBatteryOptimizationIgnored(context: Context): Boolean = context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

private fun exportCsv(context: Context, samples: List<BatterySample>) {
    val file = File(context.cacheDir, "drainly-history.csv")
    file.bufferedWriter().use { writer ->
        writer.appendLine("timestamp,level_percent,charge_mah,charging,temperature_c")
        samples.forEach { sample -> writer.appendLine("${sample.timestamp},${sample.level},${sample.chargeCounterMah ?: ""},${sample.charging},${sample.temperatureTenthsC / 10.0}") }
    }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
        type = "text/csv"; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }, "Drainly history export"))
}

private fun shareConfiguration(context: Context, configuration: String) {
    val file = File(context.cacheDir, "drainly-settings.json")
    file.writeText(configuration)
    shareFile(context, file, "application/json", "Drainly settings export")
}

private fun exportChartPng(context: Context, samples: List<BatterySample>) {
    if (samples.size < 2) {
        Toast.makeText(context, "Для экспорта графика нужно хотя бы два измерения", Toast.LENGTH_LONG).show()
        return
    }
    val width = 1440; val height = 800; val left = 120f; val top = 64f; val right = 56f; val bottom = 96f
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bitmap)
    val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(70, 70, 70); strokeWidth = 1f }
    val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(114, 230, 185); strokeWidth = 2f; strokeCap = android.graphics.Paint.Cap.ROUND }
    val charging = Paint(line).apply { color = android.graphics.Color.rgb(181, 241, 210) }
    val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.LTGRAY; textSize = 28f }
    canvas.drawColor(android.graphics.Color.BLACK)
    val minLevel = (samples.minOf { it.level } - 1).coerceAtLeast(0)
    val maxLevel = (samples.maxOf { it.level } + 1).coerceAtMost(100)
    val levelRange = (maxLevel - minLevel).coerceAtLeast(1)
    val start = samples.first().timestamp; val span = (samples.last().timestamp - start).coerceAtLeast(1L)
    fun x(sample: BatterySample) = left + (sample.timestamp - start).toFloat() / span * (width - left - right)
    fun y(sample: BatterySample) = top + (maxLevel - sample.level).toFloat() / levelRange * (height - top - bottom)
    listOf(0f, .5f, 1f).forEach { fraction -> canvas.drawLine(left, top + (height - top - bottom) * fraction, width - right, top + (height - top - bottom) * fraction, grid) }
    canvas.drawText("$maxLevel%", 16f, top + 10f, text); canvas.drawText("$minLevel%", 16f, height - bottom + 10f, text)
    samples.zipWithNext().forEach { (a, b) -> canvas.drawLine(x(a), y(a), x(b), y(b), if (a.charging) charging else line) }
    canvas.drawText(timeLabel(samples.first().timestamp).replace("\n", " "), left, height - 34f, text)
    val endLabel = timeLabel(samples.last().timestamp).replace("\n", " ")
    canvas.drawText(endLabel, width - right - text.measureText(endLabel), height - 34f, text)
    val file = File(context.cacheDir, "drainly-chart.png")
    file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    bitmap.recycle()
    shareFile(context, file, "image/png", "Drainly chart")
}

private fun shareFile(context: Context, file: File, mimeType: String, chooserTitle: String) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
        type = mimeType; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }, chooserTitle))
}

private data class AppPalette(
    val id: String, val name: String, val primary: Color, val onPrimary: Color,
    val secondary: Color, val onSecondary: Color, val container: Color, val onContainer: Color, val surfaceVariant: Color, val isDark: Boolean = true,
)

private val AppPalettes = listOf(
    AppPalette("jade", "Нефрит", Color(0xFF72E6B9), Color(0xFF003826), Color(0xFFB5F1D2), Color(0xFF103426), Color(0xFF1D3A2E), Color(0xFFD7F8E7), Color(0xFF192A20)),
    AppPalette("ocean", "Океан", Color(0xFF77D5FF), Color(0xFF003548), Color(0xFFB9E9FF), Color(0xFF063348), Color(0xFF17394B), Color(0xFFD1F0FF), Color(0xFF172832)),
    AppPalette("amber", "Янтарь", Color(0xFFFFC36A), Color(0xFF452A00), Color(0xFFFFDEAB), Color(0xFF442B05), Color(0xFF493512), Color(0xFFFFE7BE), Color(0xFF302515)),
    AppPalette("violet", "Аметист", Color(0xFFD0BCFF), Color(0xFF381E72), Color(0xFFE9DDFF), Color(0xFF37235D), Color(0xFF392B52), Color(0xFFF0E7FF), Color(0xFF292033)),
    AppPalette("rose", "Роза", Color(0xFFFFB1C8), Color(0xFF651A35), Color(0xFFFFD9E3), Color(0xFF5D2034), Color(0xFF4D2635), Color(0xFFFFE8EE), Color(0xFF33202A)),
    AppPalette("jade_light", "Нефрит · светлая", Color(0xFF006C4B), Color.White, Color(0xFF306A55), Color.White, Color(0xFFC0F3D9), Color(0xFF003826), Color(0xFFD8EDE1), false),
    AppPalette("ocean_light", "Океан · светлая", Color(0xFF006686), Color.White, Color(0xFF36677A), Color.White, Color(0xFFC5EDFF), Color(0xFF003548), Color(0xFFD8EBF1), false),
    AppPalette("amber_light", "Янтарь · светлая", Color(0xFF855300), Color.White, Color(0xFF765B2B), Color.White, Color(0xFFFFDFAB), Color(0xFF2A1800), Color(0xFFF5E8D1), false),
    AppPalette("violet_light", "Аметист · светлая", Color(0xFF6750A4), Color.White, Color(0xFF625B71), Color.White, Color(0xFFE9DDFF), Color(0xFF281542), Color(0xFFEAE4F2), false),
    AppPalette("rose_light", "Роза · светлая", Color(0xFF9A405B), Color.White, Color(0xFF785663), Color.White, Color(0xFFFFD9E3), Color(0xFF3E001D), Color(0xFFF6E0E7), false),
)

private val SystemPalette = AppPalette("system", "Как в системе", Color(0xFF6750A4), Color.White, Color(0xFF625B71), Color.White, Color(0xFFE9DDFF), Color(0xFF281542), Color(0xFFEAE4F2))
*/
