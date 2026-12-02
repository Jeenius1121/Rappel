package com.rappel.app.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rappel.app.BuildConfig
import com.rappel.app.RappelApp
import com.rappel.app.capture.Draft
import com.rappel.app.data.Fmt
import com.rappel.app.data.Prefs
import com.rappel.app.data.Reminder
import com.rappel.app.data.Repo
import com.rappel.app.reminders.Notifications
import com.rappel.app.reminders.ReminderManager
import com.rappel.app.update.Updater
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun AgendaScreen(
    resumeTick: Int,
    highlight: Long?,
    onHighlightConsumed: () -> Unit,
    onOpenSettings: () -> Unit,
    onDictate: () -> Unit,
    onRequestNotifications: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val items by Repo.items.collectAsState()
    val prefsTick by Prefs.changes.collectAsState()
    val update by Updater.state.collectAsState()

    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(resumeTick) {
        while (true) {
            now = LocalDateTime.now()
            delay(30_000)
        }
    }
    val nowMs = System.currentTimeMillis()
    val sections = remember(items, now) { Agenda.sections(items, now, System.currentTimeMillis()) }

    var editing by remember { mutableStateOf<Draft?>(null) }
    var showDone by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(highlight) {
        val id = highlight ?: return@LaunchedEffect
        Repo.get(id)?.let { editing = Draft.of(it) }
        onHighlightConsumed()
    }

    fun toggle(r: Reminder) {
        val before = r
        ReminderManager.toggleDone(context, r.id)
        val after = Repo.get(r.id)
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val msg = when {
                after == null -> return@launch
                before.isRecurring && !before.done -> "Prochain : " + Fmt.whenLabel(after)
                after.done -> "« ${r.title} » fait ✓"
                else -> return@launch
            }
            val res = snackbar.showSnackbar(msg, actionLabel = "Annuler", duration = SnackbarDuration.Short)
            if (res == SnackbarResult.ActionPerformed) {
                if (before.isRecurring && !before.done) ReminderManager.save(context, before) else ReminderManager.toggleDone(context, r.id)
            }
        }
    }

    fun delete(r: Reminder) {
        ReminderManager.delete(context, r.id)
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val res = snackbar.showSnackbar("Rappel supprimé", actionLabel = "Annuler", duration = SnackbarDuration.Short)
            if (res == SnackbarResult.ActionPerformed) ReminderManager.restore(context, r)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Mes rappels", fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(onClick = onOpenSettings) { Icon(Icons.Outlined.Settings, contentDescription = "Réglages") }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SmallFloatingActionButton(onClick = { editing = Draft() }) {
                    Icon(Icons.Filled.Add, contentDescription = "Ajouter sans la voix")
                }
                ExtendedFloatingActionButton(
                    onClick = onDictate,
                    icon = { Icon(Icons.Filled.Mic, contentDescription = null) },
                    text = { Text("Dicter") },
                )
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 12.dp, end = 12.dp,
                top = padding.calculateTopPadding() + 4.dp,
                bottom = padding.calculateBottomPadding() + 140.dp,
            ),
        ) {
            // --- Encadrés : autorisations, mise à jour, premiers pas ---
            item(key = "banners") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 4.dp)) {
                    // « version » change à chaque retour dans l'appli : les autorisations sont relues.
                    Banners(
                        version = resumeTick * 1000 + prefsTick,
                        update = update,
                        onOpenSettings = onOpenSettings,
                        onRequestNotifications = onRequestNotifications,
                    )
                }
            }

            if (sections.isEmpty()) {
                item(key = "empty") { EmptyState(onDictate) }
            }

            for (section in sections) {
                val isDone = section.kind == Agenda.Kind.DONE
                item(key = "h-" + section.key) {
                    SectionHeader(
                        title = section.title,
                        count = section.items.size,
                        warning = section.kind == Agenda.Kind.OVERDUE,
                        expandable = isDone,
                        expanded = showDone,
                        onToggle = { showDone = !showDone },
                        modifier = Modifier.animateItem(),
                    )
                }
                if (!isDone || showDone) {
                    items(section.items, key = { section.key + "-" + it.id }) { r ->
                        ReminderRow(
                            r = r,
                            kind = section.kind,
                            now = now,
                            nowMs = nowMs,
                            onToggle = { toggle(r) },
                            onClick = { editing = Draft.of(r) },
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
            }
        }
    }

    editing?.let { d ->
        EditSheet(
            draft = d,
            onChange = { editing = it },
            onDismiss = { editing = null },
            onSave = {
                val existing = d.id?.let { Repo.get(it) }
                ReminderManager.save(context, d.toReminder(existing?.id ?: Repo.newId(), existing))
                editing = null
            },
            onDelete = d.id?.let { id -> { Repo.get(id)?.let { delete(it) }; editing = null } },
            onDone = d.id?.let { id ->
                { Repo.get(id)?.let { if (!it.done) toggle(it) }; editing = null }
            },
        )
    }
}

@Composable
private fun Banners(
    @Suppress("UNUSED_PARAMETER") version: Int,
    update: Updater.State,
    onOpenSettings: () -> Unit,
    onRequestNotifications: () -> Unit,
) {
    val context = LocalContext.current

    if (!Notifications.canPost(context)) {
        Banner(
            icon = Icons.Outlined.NotificationsActive,
            title = "Notifications désactivées",
            text = "Sans elles, Rappel ne peut pas te prévenir.",
            action = "Autoriser",
            onAction = onRequestNotifications,
            warning = true,
        )
    }
    if (!ReminderManager.canExact(context) && Build.VERSION.SDK_INT >= 31) {
        Banner(
            icon = Icons.Outlined.Alarm,
            title = "Rappels à l'heure pile",
            text = "Autorise les « alarmes et rappels » pour être prévenu à la minute près.",
            action = "Autoriser",
            onAction = {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + context.packageName))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            },
            warning = true,
        )
    }

    val pending = Prefs.latestVersionCode > BuildConfig.VERSION_CODE
    when (update) {
        is Updater.State.Downloading -> Banner(
            icon = Icons.Outlined.SystemUpdate,
            title = "Téléchargement de la mise à jour… ${update.percent} %",
            progress = update.percent / 100f,
        )
        is Updater.State.Installing -> Banner(
            icon = Icons.Outlined.SystemUpdate,
            title = "Installation de la mise à jour…",
            text = "L'appli va se fermer quelques secondes.",
        )
        is Updater.State.Available -> Banner(
            icon = Icons.Outlined.SystemUpdate,
            title = "Nouvelle version disponible (${update.release.versionName})",
            text = if (Prefs.autoUpdate) "Elle s'installera toute seule dès que tu quitteras l'appli." else null,
            action = "Installer maintenant",
            onAction = { RappelApp.scope.launch { Updater.downloadAndInstall(context.applicationContext, update.release) } },
        )
        is Updater.State.Error -> if (pending) Banner(
            icon = Icons.Outlined.SystemUpdate,
            title = "Mise à jour en attente",
            text = update.message,
            action = "Réessayer",
            onAction = { RappelApp.scope.launch { Updater.check()?.let { Updater.downloadAndInstall(context.applicationContext, it) } } },
            warning = true,
        )
        else -> if (pending) Banner(
            icon = Icons.Outlined.SystemUpdate,
            title = "Nouvelle version disponible (${Prefs.latestVersionName})",
            text = if (Prefs.autoUpdate) "Elle s'installera toute seule dès que tu quitteras l'appli." else null,
            action = "Installer maintenant",
            onAction = { RappelApp.scope.launch { Updater.check()?.let { Updater.downloadAndInstall(context.applicationContext, it) } } },
        )
    }
    if (Prefs.autoUpdate && !Updater.canInstall(context)) {
        Banner(
            icon = Icons.Outlined.SystemUpdate,
            title = "Mises à jour automatiques",
            text = "Autorise Rappel à « installer des applis inconnues » : les nouvelles versions s'installeront toutes seules, sans rien réinstaller.",
            action = "Autoriser",
            onAction = { runCatching { context.startActivity(Updater.installPermissionIntent(context)) } },
        )
    }
    if (!Prefs.onboardingDone) {
        Banner(
            icon = Icons.Outlined.TouchApp,
            title = "Dicte sans ouvrir l'appli",
            text = "Choisis ton raccourci : appui long sur une touche de volume, tuile des réglages rapides, widget, ou mot-clé « Rappel ».",
            action = "Configurer",
            onAction = onOpenSettings,
            dismiss = "Plus tard",
            onDismiss = { Prefs.onboardingDone = true },
        )
    }
}

@Composable
private fun EmptyState(onDictate: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("🗓️", style = MaterialTheme.typography.displayMedium)
        Spacer(Modifier.height(12.dp))
        Text("Rien de prévu pour l'instant", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Text(
            "Touche « Dicter » et dis par exemple :\n« Faire les courses demain à 18h »\n« Appeler le garage lundi matin »\n« Sport tous les mardis à 19h »",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        Button(onClick = onDictate) {
            Icon(Icons.Filled.Mic, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Dicter un rappel")
        }
    }
}

@Composable
private fun SectionHeader(
    title: String,
    count: Int,
    warning: Boolean,
    expandable: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .then(if (expandable) Modifier.clickable(onClick = onToggle) else Modifier)
            .padding(start = 8.dp, end = 8.dp, top = 18.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = if (warning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.width(8.dp))
        Text("$count", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (expandable) {
            Spacer(Modifier.weight(1f))
            Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null)
        }
    }
}

@Composable
private fun ReminderRow(
    r: Reminder,
    kind: Agenda.Kind,
    now: LocalDateTime,
    nowMs: Long,
    onToggle: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sub = Agenda.subtitle(r, kind, now, nowMs)
    val due = Agenda.shownDue(r, nowMs)
    val past = !r.done && due != null && !r.allDay && due.isBefore(now) ||
        !r.done && due != null && r.allDay && due.toLocalDate().isBefore(LocalDate.now())
    ListItem(
        modifier = modifier.clickable(onClick = onClick),
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surface),
        leadingContent = { Checkbox(checked = r.done, onCheckedChange = { onToggle() }) },
        headlineContent = {
            Text(
                r.title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                textDecoration = if (r.done) TextDecoration.LineThrough else null,
                color = if (r.done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        supportingContent = if (sub.isEmpty() && !r.isRecurring && r.note.isBlank()) null else {
            {
                Column {
                    if (sub.isNotEmpty()) {
                        Text(sub, color = if (past) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (r.isRecurring) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Repeat, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(Fmt.recurrence(r.recurrence), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (r.note.isNotBlank()) {
                        Text(r.note, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        },
        trailingContent = if (r.remindBeforeMin < 0 && r.due != null && !r.done) {
            { Icon(Icons.Outlined.NotificationsOff, contentDescription = "Sans notification", modifier = Modifier.size(18.dp)) }
        } else null,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditSheet(
    draft: Draft,
    onChange: (Draft) -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
    onDelete: (() -> Unit)?,
    onDone: (() -> Unit)?,
) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state) {
        Column(
            Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
        ) {
            Text(
                if (draft.id == null) "Nouveau rappel" else "Modifier le rappel",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            if (draft.spoken.isNotBlank()) {
                Text(
                    "Dicté : « ${draft.spoken} »",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            ReminderEditor(draft = draft, onChange = onChange, modifier = Modifier.padding(top = 16.dp))
            Row(
                Modifier.fillMaxWidth().padding(top = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onDelete != null) {
                    TextButton(onClick = onDelete, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                        Icon(Icons.Outlined.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Supprimer")
                    }
                }
                Spacer(Modifier.weight(1f))
                if (onDone != null) {
                    OutlinedButton(onClick = onDone, contentPadding = PaddingValues(horizontal = 14.dp)) { Text("Fait ✓") }
                }
                Button(onClick = onSave, enabled = draft.title.isNotBlank()) { Text("Enregistrer") }
            }
        }
    }
}
