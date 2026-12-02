package com.rappel.app.ui

import android.Manifest
import android.app.NotificationManager
import android.app.StatusBarManager
import android.app.TimePickerDialog
import android.app.role.RoleManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ShortText
import androidx.compose.material.icons.automirrored.outlined.VolumeDown
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Assistant
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.rappel.app.BuildConfig
import com.rappel.app.R
import com.rappel.app.RappelApp
import com.rappel.app.capture.CaptureLauncher
import com.rappel.app.data.Fmt
import com.rappel.app.data.KeyGesture
import com.rappel.app.data.Prefs
import com.rappel.app.data.Repo
import com.rappel.app.data.SpeakMode
import com.rappel.app.data.toLocalDateTime
import com.rappel.app.reminders.CalendarSync
import com.rappel.app.reminders.Notifications
import com.rappel.app.reminders.ReminderManager
import com.rappel.app.triggers.CaptureTileService
import com.rappel.app.triggers.HotwordService
import com.rappel.app.triggers.MicWidgetProvider
import com.rappel.app.triggers.VolumeKeyService
import com.rappel.app.triggers.VoskModel
import com.rappel.app.update.UpdateWorker
import com.rappel.app.update.Updater
import kotlinx.coroutines.launch
import java.time.LocalDateTime

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(resumeTick: Int, onBack: () -> Unit, onDictate: () -> Unit, onRequestNotifications: () -> Unit) {
    BackHandler(onBack = onBack)
    val prefsTick by Prefs.changes.collectAsState()
    val v = resumeTick * 1000 + prefsTick
    val scroll = rememberScrollState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Réglages", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour") }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .padding(padding)
                .padding(horizontal = 16.dp)
                .padding(bottom = 32.dp),
        ) {
            TriggersSection(v)
            DictationSection(v, onDictate)
            RemindersSection(v, onRequestNotifications)
            UpdatesSection(v)
            AboutSection()
        }
    }
}

// --- Déclencheurs ------------------------------------------------------------------------------------

@Composable
private fun TriggersSection(v: Int) {
    RefreshOn(v)
    val context = LocalContext.current
    SectionTitle("Dicter sans ouvrir l'appli")
    Text(
        "Choisis un ou plusieurs raccourcis. La fenêtre de dictée s'ouvre par-dessus ce que tu fais, même téléphone verrouillé.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, bottom = 10.dp),
    )
    SettingsCard {
        // 1. Touche de volume (service d'accessibilité)
        val volumeOn = VolumeKeyService.isEnabled(context)
        ActionRow(
            icon = Icons.AutoMirrored.Outlined.VolumeDown,
            title = "Touche de volume",
            subtitle = "Appui long (ou double appui) sur une touche de volume, écran allumé. Un appui normal règle toujours le volume.",
            done = volumeOn,
            action = if (volumeOn) "Réglages" else "Activer",
            onAction = { open(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
            extra = {
                Column {
                    if (!volumeOn) {
                        Text(
                            "Dans « Accessibilité », touche « Rappel – touche volume » puis active-le." +
                                if (Build.VERSION.SDK_INT >= 33) {
                                    " Si Android affiche « Paramètre restreint » : ouvre les infos de l'appli, menu ⋮ en haut à droite → « Autoriser les paramètres restreints », puis recommence."
                                } else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (Build.VERSION.SDK_INT >= 33) {
                            TextButton(onClick = { open(context, appDetailsIntent(context)) }) { Text("Infos de l'appli") }
                        }
                    }
                    ChoiceRow(
                        title = "Touche",
                        options = listOf(KeyEvent.KEYCODE_VOLUME_DOWN to "Volume bas", KeyEvent.KEYCODE_VOLUME_UP to "Volume haut"),
                        selected = Prefs.volumeKeyCode,
                        onSelect = { Prefs.volumeKeyCode = it },
                    )
                    ChoiceRow(
                        title = "Geste",
                        options = listOf(KeyGesture.LONG_PRESS to "Appui long", KeyGesture.DOUBLE_PRESS to "Double appui"),
                        selected = Prefs.volumeGesture,
                        onSelect = { Prefs.volumeGesture = it },
                    )
                }
            },
        )
        HorizontalDivider()

        // 2. Tuile des réglages rapides
        ActionRow(
            icon = Icons.Outlined.TouchApp,
            title = "Tuile « Dicter »",
            subtitle = if (Build.VERSION.SDK_INT >= 33) {
                "Dans les réglages rapides (glisser du haut de l'écran)."
            } else {
                "Glisse deux fois du haut de l'écran, touche ✏️ (modifier) et fais glisser la tuile « Dicter » dans la liste."
            },
            action = if (Build.VERSION.SDK_INT >= 33) "Ajouter" else null,
            onAction = { if (Build.VERSION.SDK_INT >= 33) requestTile(context) },
        )
        HorizontalDivider()

        // 3. Widget
        val widgetOn = hasWidget(context)
        ActionRow(
            icon = Icons.Outlined.Widgets,
            title = "Widget micro",
            subtitle = "Un gros bouton micro sur l'écran d'accueil, avec ton prochain rappel.",
            done = widgetOn,
            action = "Ajouter",
            onAction = {
                if (!requestWidget(context)) toast(context, "Ajoute-le depuis l'écran d'accueil : appui long → Widgets → Rappel.")
            },
        )
        HorizontalDivider()

        // 4. Raccourci et icône « Dicter »
        var iconOn by remember { mutableStateOf(isDictateIconEnabled(context)) }
        ActionRow(
            icon = Icons.Outlined.Apps,
            title = "Icône « Dicter »",
            subtitle = "Une icône qui lance directement l'écoute. Astuce : un appui long sur l'icône Rappel propose aussi « Dicter ».",
            done = iconOn,
            action = "Épingler",
            onAction = {
                if (!requestShortcut(context)) toast(context, "Ton écran d'accueil ne permet pas d'épingler de raccourci.")
            },
            extra = {
                SwitchRowCompact("Icône « Dicter » dans la liste des applis", iconOn) {
                    setDictateIconEnabled(context, it)
                    iconOn = it
                }
            },
        )
        HorizontalDivider()

        // 5. Assistant du téléphone
        val assistantOn = isDefaultAssistant(context)
        ActionRow(
            icon = Icons.Outlined.Assistant,
            title = "Bouton assistant",
            subtitle = "Choisis Rappel comme « appli d'assistance numérique » : l'appui long sur le bouton d'accueil (ou le bouton marche, selon le téléphone) ouvre la dictée.",
            done = assistantOn,
            action = if (assistantOn) "Réglages" else "Choisir",
            onAction = {
                open(context, Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) ||
                    open(context, Intent(Settings.ACTION_VOICE_INPUT_SETTINGS))
            },
        )
        HorizontalDivider()

        // 6. Mot-clé
        HotwordRow()
        HorizontalDivider()

        // 7. Ouverture depuis l'arrière-plan
        val overlayOn = Settings.canDrawOverlays(context)
        ActionRow(
            icon = Icons.Outlined.Layers,
            title = "Ouverture instantanée",
            subtitle = "« Afficher par-dessus les autres applis » permet à la fenêtre de dictée de s'ouvrir directement depuis le mot-clé (sinon une notification s'affiche).",
            done = overlayOn,
            action = if (overlayOn) null else "Autoriser",
            onAction = {
                open(context, Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + context.packageName)))
            },
        )
    }
}

@Composable
private fun SwitchRowCompact(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    // Toute la ligne est cliquable, pas seulement l'interrupteur.
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = onChange),
    ) {
        Text(title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        androidx.compose.material3.Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun HotwordRow() {
    val context = LocalContext.current
    val status by HotwordService.status.collectAsState()
    val model by VoskModel.state.collectAsState()
    LaunchedEffect(Unit) { VoskModel.refresh(context) }
    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) activateHotword(context.applicationContext) else toast(context, "Le micro est nécessaire pour le mot-clé.")
    }
    val enabled = Prefs.hotwordEnabled
    ActionRow(
        icon = Icons.Outlined.RecordVoiceOver,
        title = "Mot-clé mains libres",
        subtitle = "Dis « ${Prefs.hotword.replaceFirstChar { it.titlecase() }} » puis, après la vibration, ton rappel. " +
            "Détection 100 % hors-ligne. Consomme un peu de batterie.",
        done = enabled && status == HotwordService.Status.LISTENING,
        extra = {
            Column {
                SwitchRowCompact("Écouter le mot-clé", enabled) { on ->
                    if (on) {
                        if (HotwordService.hasMicPermission(context)) activateHotword(context.applicationContext)
                        else micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    } else {
                        Prefs.hotwordEnabled = false
                        HotwordService.stop(context)
                    }
                }
                when (val m = model) {
                    is VoskModel.State.Downloading -> {
                        Text("Téléchargement du modèle vocal (${VoskModel.SIZE_MB} Mo)… ${m.percent} %", style = MaterialTheme.typography.bodySmall)
                        LinearProgressIndicator(progress = { m.percent / 100f }, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
                    }
                    is VoskModel.State.Unpacking -> Text("Installation du modèle vocal…", style = MaterialTheme.typography.bodySmall)
                    is VoskModel.State.Error -> Text(m.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    else -> if (!enabled && model !is VoskModel.State.Ready) {
                        Text(
                            "À la première activation, un modèle vocal français de ${VoskModel.SIZE_MB} Mo est téléchargé (une seule fois).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (enabled) {
                    Text(
                        when (status) {
                            HotwordService.Status.LISTENING -> "🎧 À l'écoute"
                            HotwordService.Status.STARTING -> "Démarrage…"
                            HotwordService.Status.PAUSED -> "En pause (écran éteint, appel ou dictée en cours)"
                            HotwordService.Status.ERROR -> "Erreur : réessaie de l'activer"
                            HotwordService.Status.STOPPED -> "Arrêté"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (status == HotwordService.Status.STOPPED) {
                        TextButton(onClick = { HotwordService.start(context) }) { Text("Relancer l'écoute") }
                    }
                }
                var word by remember { mutableStateOf(Prefs.hotword) }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                    OutlinedTextField(
                        value = word,
                        onValueChange = { word = it },
                        label = { Text("Mot-clé") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = {
                            saveHotword(context, word)
                        }),
                    )
                    if (word.trim().lowercase() != Prefs.hotword) {
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = { saveHotword(context, word) }) { Text("OK") }
                    }
                }
                Text(
                    "Choisis un mot français courant de 2 syllabes ou plus (ex. : rappel, agenda, mémo).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SwitchRowCompact("Écouter aussi écran éteint (plus de batterie)", Prefs.hotwordScreenOff) {
                    Prefs.hotwordScreenOff = it
                }
            }
        },
    )
}

private fun saveHotword(context: Context, word: String) {
    val w = word.trim().lowercase()
    if (w.length < 3) {
        toast(context, "Mot-clé trop court.")
        return
    }
    Prefs.hotword = w
    HotwordService.reload()
    toast(context, "Mot-clé : « $w »")
}

private fun activateHotword(app: Context) {
    if (VoskModel.isReady(app)) {
        Prefs.hotwordEnabled = true
        HotwordService.start(app)
        return
    }
    RappelApp.scope.launch {
        if (VoskModel.download(app)) {
            Prefs.hotwordEnabled = true
            HotwordService.startOrNotify(app)
        }
    }
}

// --- Dictée --------------------------------------------------------------------------------------------

@Composable
private fun DictationSection(v: Int, onDictate: () -> Unit) {
    RefreshOn(v)
    SectionTitle("Dictée")
    SettingsCard {
        ChoiceRow(
            title = "Lire les questions à voix haute",
            subtitle = "« Pour quand ? », « À quelle heure ? »…",
            options = listOf(
                SpeakMode.HANDS_FREE to "En mains libres",
                SpeakMode.ALWAYS to "Toujours",
                SpeakMode.NEVER to "Jamais",
            ),
            selected = Prefs.speakMode,
            onSelect = { Prefs.speakMode = it },
        )
        SwitchRow(
            title = "Écouter la réponse tout de suite",
            subtitle = "Après une question, le micro s'ouvre seul.",
            checked = Prefs.autoListenAnswer,
            onChange = { Prefs.autoListenAnswer = it },
        )
        SwitchRow(
            title = "Enregistrer automatiquement",
            subtitle = "Quand tout est compris, enregistre après un court compte à rebours.",
            checked = Prefs.autoSave,
            onChange = { Prefs.autoSave = it },
        )
        if (Prefs.autoSave) {
            ChoiceRow(
                title = "Délai avant enregistrement",
                options = listOf(2 to "2 s", 3 to "3 s", 5 to "5 s", 8 to "8 s"),
                selected = Prefs.autoSaveSeconds,
                onSelect = { Prefs.autoSaveSeconds = it },
            )
        }
        SwitchRow(
            title = "Micro dès l'ouverture de l'appli",
            checked = Prefs.listenOnAppOpen,
            onChange = { Prefs.listenOnAppOpen = it },
        )
        SwitchRow(
            title = "Vibrer quand l'écoute commence",
            checked = Prefs.vibrateOnListen,
            onChange = { Prefs.vibrateOnListen = it },
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.End) {
            OutlinedButton(onClick = onDictate) { Text("Essayer la dictée") }
        }
    }
}

// --- Rappels ---------------------------------------------------------------------------------------------

@Composable
private fun RemindersSection(v: Int, onRequestNotifications: () -> Unit) {
    RefreshOn(v)
    val context = LocalContext.current
    SectionTitle("Rappels")
    SettingsCard {
        ChoiceRow(
            title = "Me prévenir, par défaut",
            options = listOf(0, 5, 10, 15, 30, 60, 1440).map { it to Fmt.remindBefore(it) },
            selected = Prefs.defaultRemindBefore,
            onSelect = { Prefs.defaultRemindBefore = it },
        )
        SwitchRow(
            title = "Me prévenir aussi la veille",
            subtitle = "Un rappel la veille à la même heure, pour les nouveaux rappels.",
            checked = Prefs.defaultDayBefore,
            onChange = { Prefs.defaultDayBefore = it },
        )
        val allDay = Prefs.allDayTime
        ActionRow(
            icon = null,
            title = "Heure des rappels « toute la journée »",
            subtitle = Fmt.time(allDay),
            action = "Changer",
            onAction = {
                TimePickerDialog(context, { _, h, m ->
                    Prefs.allDayMinutes = h * 60 + m
                    ReminderManager.rescheduleAll(context)
                }, allDay.hour, allDay.minute, true).show()
            },
        )
        HorizontalDivider()
        val notifOn = Notifications.canPost(context)
        ActionRow(
            icon = null,
            title = "Notifications",
            done = notifOn,
            action = if (notifOn) null else "Autoriser",
            onAction = onRequestNotifications,
        )
        if (Build.VERSION.SDK_INT >= 31) {
            val exact = ReminderManager.canExact(context)
            ActionRow(
                icon = null,
                title = "Alarmes à l'heure exacte",
                done = exact,
                action = if (exact) null else "Autoriser",
                onAction = {
                    open(context, Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + context.packageName)))
                },
            )
        }
        val battery = isIgnoringBattery(context)
        ActionRow(
            icon = Icons.Outlined.BatteryChargingFull,
            title = "Pas d'économie de batterie pour Rappel",
            subtitle = "Recommandé : évite que le téléphone retarde les rappels ou coupe le mot-clé.",
            done = battery,
            action = if (battery) null else "Autoriser",
            onAction = {
                open(context, Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + context.packageName))) ||
                    open(context, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            },
        )
        if (Build.VERSION.SDK_INT >= 34) {
            val fsi = context.getSystemService(NotificationManager::class.java)?.canUseFullScreenIntent() == true
            if (!fsi) {
                ActionRow(
                    icon = null,
                    title = "Notifications plein écran",
                    subtitle = "Permet d'ouvrir la dictée écran verrouillé quand l'ouverture directe n'est pas possible.",
                    done = false,
                    action = "Autoriser",
                    onAction = {
                        open(context, Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:" + context.packageName)))
                    },
                )
            }
        }
        HorizontalDivider()
        CalendarRow(v)
        HorizontalDivider()
        ActionRow(
            icon = null,
            title = "Effacer les rappels terminés",
            action = "Effacer",
            onAction = {
                Repo.purgeDone(0)
                MicWidgetProvider.refresh(context)
                toast(context, "Rappels terminés effacés.")
            },
        )
    }
}

@Composable
private fun CalendarRow(v: Int) {
    RefreshOn(v)
    val context = LocalContext.current
    var askedAt by remember { mutableStateOf(0L) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res.values.all { it }) {
            enableCalendar(context.applicationContext)
        } else if (android.os.SystemClock.elapsedRealtime() - askedAt < 600) {
            // Réponse instantanée : Android n'affiche plus la question (refusée auparavant).
            // On ouvre la page de l'appli pour autoriser l'agenda à la main.
            toast(context, "Autorise « Agenda » dans Autorisations, puis reviens.")
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        } else {
            toast(context, "Accès à l'agenda refusé.")
        }
    }
    val on = Prefs.calendarSync && CalendarSync.hasPermission(context)
    ActionRow(
        icon = Icons.Outlined.CalendarMonth,
        title = "Copier dans l'agenda du téléphone",
        subtitle = "Tes rappels datés apparaissent aussi dans Google Agenda (ou l'agenda de ton choix).",
        done = on,
        extra = {
            Column {
                SwitchRowCompact("Synchroniser", on) { enable ->
                    if (enable) {
                        if (CalendarSync.hasPermission(context)) enableCalendar(context.applicationContext)
                        else {
                            askedAt = android.os.SystemClock.elapsedRealtime()
                            launcher.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR))
                        }
                    } else {
                        Prefs.calendarSync = false
                    }
                }
                if (on) {
                    val cals = remember(Prefs.calendarId) { CalendarSync.calendars(context) }
                    if (cals.isNotEmpty()) {
                        val selected = cals.firstOrNull { it.id == Prefs.calendarId }?.id ?: cals.first().id
                        ChoiceRow(
                            title = "Agenda",
                            options = cals.map { it.id to it.name },
                            selected = selected,
                            onSelect = { Prefs.calendarId = it },
                        )
                    } else {
                        Text("Aucun agenda modifiable trouvé.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
    )
}

private fun enableCalendar(app: Context) {
    Prefs.calendarSync = true
    if (Prefs.calendarId < 0) {
        CalendarSync.calendars(app).firstOrNull()?.let { Prefs.calendarId = it.id }
    }
    RappelApp.scope.launch {
        for (r in Repo.items.value) {
            if (r.done || r.due == null) continue
            val eventId = CalendarSync.upsert(app, r)
            if (eventId != null && eventId != r.calendarEventId) Repo.update(r.id) { it.copy(calendarEventId = eventId) }
        }
    }
}

// --- Mises à jour ------------------------------------------------------------------------------------------

@Composable
private fun UpdatesSection(v: Int) {
    RefreshOn(v)
    val context = LocalContext.current
    val state by Updater.state.collectAsState()
    SectionTitle("Mises à jour")
    SettingsCard {
        val last = Prefs.lastUpdateCheck
        ActionRow(
            icon = null,
            title = "Version installée : ${BuildConfig.VERSION_NAME}",
            subtitle = if (last > 0) "Dernière vérification : " + Fmt.relative(last.toLocalDateTime(), LocalDateTime.now()) else "Jamais vérifié",
            action = "Vérifier",
            onAction = { RappelApp.scope.launch { Updater.check() } },
        )
        val status = when (val s = state) {
            Updater.State.Checking -> "Recherche…"
            Updater.State.UpToDate -> "Tu as la dernière version ✓"
            is Updater.State.Available -> "Version ${s.release.versionName} disponible"
            is Updater.State.Downloading -> "Téléchargement… ${s.percent} %"
            Updater.State.Installing -> "Installation…"
            is Updater.State.Error -> s.message
            Updater.State.Idle -> null
        }
        if (status != null) {
            Text(
                status,
                style = MaterialTheme.typography.bodyMedium,
                color = if (state is Updater.State.Error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
        val s = state
        if (s is Updater.State.Available) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.End) {
                Button(onClick = { RappelApp.scope.launch { Updater.downloadAndInstall(context.applicationContext, s.release) } }) {
                    Text("Installer maintenant")
                }
            }
        }
        if (s is Updater.State.Error || Prefs.lastUpdateError.isNotBlank()) {
            Updater.manualInstallIntent(context)?.let { intent ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { open(context, intent) }) { Text("Installer manuellement") }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        HorizontalDivider()
        SwitchRow(
            title = "Mises à jour automatiques",
            subtitle = "Les nouvelles versions s'installent toutes seules, quand tu n'utilises pas l'appli.",
            checked = Prefs.autoUpdate,
            onChange = {
                Prefs.autoUpdate = it
                UpdateWorker.schedule(context)
            },
        )
        SwitchRow(
            title = "Seulement en Wi-Fi",
            checked = Prefs.updateWifiOnly,
            onChange = {
                Prefs.updateWifiOnly = it
                UpdateWorker.schedule(context)
            },
        )
        val canInstall = Updater.canInstall(context)
        ActionRow(
            icon = null,
            title = "Autorisation d'installer",
            subtitle = if (Build.VERSION.SDK_INT >= 31) {
                "Nécessaire pour des mises à jour 100 % automatiques (sans aucune confirmation)."
            } else {
                "Nécessaire pour les mises à jour. Sur ta version d'Android, il faudra toucher « Mettre à jour » à chaque fois."
            },
            done = canInstall,
            action = if (canInstall) null else "Autoriser",
            onAction = { open(context, Updater.installPermissionIntent(context)) },
        )
    }
}

@Composable
private fun AboutSection() {
    SectionTitle("À propos")
    SettingsCard {
        ActionRow(
            icon = Icons.AutoMirrored.Outlined.ShortText,
            title = "Rappel ${BuildConfig.VERSION_NAME}",
            subtitle = "Tes rappels et ton emploi du temps, à la voix. Les rappels restent sur ton téléphone. " +
                "La dictée utilise la reconnaissance vocale d'Android ; le mot-clé fonctionne entièrement hors-ligne.",
        )
    }
}

// --- Outils -------------------------------------------------------------------------------------------------

private fun open(context: Context, intent: Intent): Boolean = try {
    context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    true
} catch (_: Exception) {
    false
}

private fun toast(context: Context, msg: String) = Toast.makeText(context, msg, Toast.LENGTH_LONG).show()

private fun appDetailsIntent(context: Context) =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName))

@RequiresApi(33)
private fun requestTile(context: Context) {
    val sbm = context.getSystemService(StatusBarManager::class.java) ?: return
    try {
        sbm.requestAddTileService(
            ComponentName(context, CaptureTileService::class.java),
            context.getString(R.string.tile_label),
            android.graphics.drawable.Icon.createWithResource(context, R.drawable.ic_mic),
            ContextCompat.getMainExecutor(context),
        ) { result ->
            when (result) {
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> toast(context, "Tuile ajoutée !")
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> toast(context, "La tuile est déjà dans tes réglages rapides.")
                else -> Unit
            }
        }
    } catch (_: Exception) {
        toast(context, "Ajoute la tuile depuis les réglages rapides (bouton ✏️).")
    }
}

private fun hasWidget(context: Context): Boolean = try {
    AppWidgetManager.getInstance(context)
        .getAppWidgetIds(ComponentName(context, MicWidgetProvider::class.java)).isNotEmpty()
} catch (_: Exception) {
    false
}

private fun requestWidget(context: Context): Boolean {
    val awm = AppWidgetManager.getInstance(context) ?: return false
    if (!awm.isRequestPinAppWidgetSupported) return false
    return awm.requestPinAppWidget(ComponentName(context, MicWidgetProvider::class.java), null, null)
}

private fun requestShortcut(context: Context): Boolean {
    if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) return false
    val info = ShortcutInfoCompat.Builder(context, "dictate-pinned")
        .setShortLabel(context.getString(R.string.dictate_label))
        .setLongLabel(context.getString(R.string.dictate_long_label))
        .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_dictate))
        .setIntent(CaptureLauncher.intent(context, CaptureLauncher.SRC_SHORTCUT))
        .build()
    return ShortcutManagerCompat.requestPinShortcut(context, info, null)
}

private const val DICTATE_ALIAS = "com.rappel.app.capture.DictateAlias"

private fun isDictateIconEnabled(context: Context): Boolean {
    val state = context.packageManager.getComponentEnabledSetting(ComponentName(context, DICTATE_ALIAS))
    return state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED || state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
}

private fun setDictateIconEnabled(context: Context, enabled: Boolean) {
    context.packageManager.setComponentEnabledSetting(
        ComponentName(context, DICTATE_ALIAS),
        if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
        PackageManager.DONT_KILL_APP,
    )
}

private fun isDefaultAssistant(context: Context): Boolean = try {
    if (Build.VERSION.SDK_INT >= 29) {
        context.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_ASSISTANT) == true
    } else {
        Settings.Secure.getString(context.contentResolver, "assistant")?.contains(context.packageName) == true
    }
} catch (_: Exception) {
    false
}

private fun isIgnoringBattery(context: Context): Boolean =
    context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) == true
