package com.rappel.app.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rappel.app.BuildConfig
import com.rappel.app.RappelApp
import com.rappel.app.capture.Draft
import com.rappel.app.data.Fmt
import com.rappel.app.data.Prefs
import com.rappel.app.data.Reminder
import com.rappel.app.data.Repo
import com.rappel.app.data.toLocalDateTime
import com.rappel.app.reminders.Notifications
import com.rappel.app.reminders.ReminderManager
import com.rappel.app.update.Updater
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth

private enum class AgendaTab(val label: String) { AGENDA("Agenda"), TODO("À faire"), DONE("Terminés") }

/** Lignes de la liste « Agenda » (l'index sert à défiler jusqu'à un jour). */
private sealed interface Line {
    val key: String

    data object Banners : Line { override val key = "banners" }
    data class Next(val entry: Agenda.Entry) : Line { override val key = "next" }
    data class Overdue(val entries: List<Agenda.Entry>) : Line { override val key = "overdue" }
    data class Month(val label: String, val month: YearMonth) : Line { override val key = "month-$month" }
    data class DayLine(val day: Agenda.Day) : Line { override val key = "day-${day.date}" }
    data object Empty : Line { override val key = "empty" }
}

private fun buildLines(plan: Agenda.Plan, now: LocalDateTime): List<Line> {
    val today = now.toLocalDate()
    val out = mutableListOf<Line>(Line.Banners)
    if (plan.isEmpty) {
        out += Line.Empty
        return out
    }
    plan.next(now)?.let { out += Line.Next(it) }
    if (plan.overdue.isNotEmpty()) out += Line.Overdue(plan.overdue)
    var month = YearMonth.from(today)
    for (day in plan.days) {
        val m = YearMonth.from(day.date)
        if (m != month) {
            out += Line.Month(Agenda.monthLabel(m, today), m)
            month = m
        }
        out += Line.DayLine(day)
    }
    return out
}

@OptIn(ExperimentalMaterial3Api::class)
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
    val today = now.toLocalDate()
    val plan = remember(items, now) { Agenda.plan(items, now, System.currentTimeMillis()) }
    val lines = remember(plan, now) { buildLines(plan, now) }

    var tab by rememberSaveable { mutableStateOf(AgendaTab.AGENDA) }
    var editing by remember { mutableStateOf<Draft?>(null) }
    val listState = rememberLazyListState()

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

    val open: (Reminder) -> Unit = { editing = Draft.of(it) }

    // Jour affiché en haut de la liste : surligné dans la bande des jours.
    val visibleDate by remember {
        derivedStateOf {
            listState.layoutInfo.visibleItemsInfo
                .firstOrNull { (it.key as? String)?.startsWith("day-") == true && it.offset + it.size > 24 }
                ?.let { LocalDate.parse((it.key as String).removePrefix("day-")) }
        }
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Column {
                            Text("Mon agenda", fontWeight = FontWeight.Bold)
                            Text(
                                Agenda.fullDate(today),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = onOpenSettings) { Icon(Icons.Outlined.Settings, contentDescription = "Réglages") }
                    },
                )
                PrimaryTabRow(selectedTabIndex = tab.ordinal) {
                    AgendaTab.entries.forEach { t ->
                        val count = if (t == AgendaTab.TODO) plan.todo.size else 0
                        Tab(
                            selected = tab == t,
                            onClick = { tab = t },
                            text = { Text(if (count > 0) "${t.label} ($count)" else t.label, maxLines = 1) },
                        )
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SmallFloatingActionButton(onClick = { editing = Draft(noDate = tab == AgendaTab.TODO) }) {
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
        val bottom = padding.calculateBottomPadding() + 140.dp
        Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
            when (tab) {
                AgendaTab.AGENDA -> {
                    WeekStrip(
                        today = today,
                        selected = visibleDate ?: today,
                        eventDays = remember(plan) { plan.days.map { it.date }.toSet() },
                        onPick = { d ->
                            val target = plan.days.firstOrNull { !it.date.isBefore(d) }
                            if (target?.date != d) {
                                scope.launch {
                                    snackbar.currentSnackbarData?.dismiss()
                                    snackbar.showSnackbar("Rien de prévu " + Fmt.day(d, today).replaceFirstChar { it.lowercase() })
                                }
                            }
                            val index = lines.indexOfFirst { it is Line.DayLine && it.day.date == target?.date }
                            if (index >= 0) scope.launch { listState.animateScrollToItem(index) }
                        },
                    )
                    AgendaList(
                        lines = lines,
                        state = listState,
                        now = now,
                        nowMs = nowMs,
                        bottom = bottom,
                        todoCount = plan.todo.size,
                        banners = {
                            Banners(
                                version = resumeTick * 1000 + prefsTick,
                                update = update,
                                onOpenSettings = onOpenSettings,
                                onRequestNotifications = onRequestNotifications,
                            )
                        },
                        onToggle = ::toggle,
                        onOpen = open,
                        onDictate = onDictate,
                        onShowTodo = { tab = AgendaTab.TODO },
                    )
                }
                AgendaTab.TODO -> TaskList(
                    items = plan.todo,
                    bottom = bottom,
                    header = "Sans date. Donne-leur une date pour les voir dans l'agenda.",
                    empty = "Aucune tâche sans date.\nDis par exemple « Acheter des piles » puis « Sans date ».",
                    subtitle = { r ->
                        r.note.ifBlank { null } ?: ("Ajouté " + Fmt.day(r.createdAt.toLocalDateTime().toLocalDate(), today, short = true).lowercaseFirst())
                    },
                    onToggle = ::toggle,
                    onOpen = open,
                )
                AgendaTab.DONE -> TaskList(
                    items = plan.done,
                    bottom = bottom,
                    header = null,
                    empty = "Rien de terminé pour l'instant.",
                    subtitle = { r ->
                        r.doneAt?.toLocalDateTime()?.let { at ->
                            "Fait " + Fmt.day(at.toLocalDate(), today, short = true).lowercaseFirst() + " à " + Fmt.time(at.toLocalTime())
                        }
                    },
                    onToggle = ::toggle,
                    onOpen = open,
                )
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

private fun String.lowercaseFirst(): String = replaceFirstChar { it.lowercase() }

// --- Bande des jours ------------------------------------------------------------------------------------

@Composable
private fun WeekStrip(today: LocalDate, selected: LocalDate, eventDays: Set<LocalDate>, onPick: (LocalDate) -> Unit) {
    val days = remember(today) { (0L until 35L).map { today.plusDays(it) } }
    val state = rememberLazyListState()
    LaunchedEffect(selected) {
        val i = days.indexOf(selected)
        if (i < 0) return@LaunchedEffect
        val visible = state.layoutInfo.visibleItemsInfo
        if (visible.size > 2 && i in (visible.first().index + 1) until visible.last().index) return@LaunchedEffect
        state.animateScrollToItem((i - 2).coerceAtLeast(0))
    }
    LazyRow(
        state = state,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        items(days, key = { it.toString() }) { d ->
            DayChip(d, isToday = d == today, selected = d == selected, hasEvents = d in eventDays, onClick = { onPick(d) })
        }
    }
}

@Composable
private fun DayChip(date: LocalDate, isToday: Boolean, selected: Boolean, hasEvents: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier
            .width(46.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) colors.primary.copy(alpha = 0.12f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            Agenda.weekdayShort(date),
            style = MaterialTheme.typography.labelSmall,
            color = if (isToday) colors.primary else colors.onSurfaceVariant,
        )
        Spacer(Modifier.height(2.dp))
        Box(
            Modifier.size(32.dp).background(if (isToday) colors.primary else Color.Transparent, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "${date.dayOfMonth}",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = if (isToday) colors.onPrimary else colors.onSurface,
            )
        }
        Spacer(Modifier.height(3.dp))
        Box(Modifier.size(5.dp).background(if (hasEvents) colors.primary else Color.Transparent, CircleShape))
    }
}

// --- Liste « Agenda » -------------------------------------------------------------------------------------

@Composable
private fun AgendaList(
    lines: List<Line>,
    state: LazyListState,
    now: LocalDateTime,
    nowMs: Long,
    bottom: Dp,
    todoCount: Int,
    banners: @Composable () -> Unit,
    onToggle: (Reminder) -> Unit,
    onOpen: (Reminder) -> Unit,
    onDictate: () -> Unit,
    onShowTodo: () -> Unit,
) {
    LazyColumn(
        state = state,
        modifier = Modifier.fillMaxSize().testTag("agenda"),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 2.dp, bottom = bottom),
    ) {
        items(lines, key = { it.key }) { line ->
            Box(Modifier.animateItem()) {
                when (line) {
                    Line.Banners -> Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 6.dp)) {
                        banners()
                    }
                    is Line.Next -> NextCard(line.entry, now, onOpen = { onOpen(line.entry.reminder) })
                    is Line.Overdue -> OverdueCard(line.entries, now.toLocalDate(), onToggle, onOpen)
                    is Line.Month -> Text(
                        line.label,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 6.dp, top = 22.dp, bottom = 2.dp),
                    )
                    is Line.DayLine -> DayBlock(line.day, now, nowMs, onToggle, onOpen)
                    Line.Empty -> EmptyState(onDictate, todoCount, onShowTodo)
                }
            }
        }
    }
}

/** Grande carte « Prochain » avec le compte à rebours. */
@Composable
private fun NextCard(e: Agenda.Entry, now: LocalDateTime, onOpen: () -> Unit) {
    val today = now.toLocalDate()
    val day = if (e.date == today) "Aujourd'hui" else Agenda.fullDate(e.date)
    Surface(
        onClick = onOpen,
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 6.dp),
    ) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
            Text(
                "PROCHAIN",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.5.sp,
                modifier = Modifier.alpha(0.75f),
            )
            Text(
                Agenda.countdownLong(e, now),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 4.dp),
            )
            Text(
                e.reminder.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp),
            )
            Text(
                day + " · " + Agenda.timeLabel(e).lowercaseFirst(),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.alpha(0.85f),
            )
        }
    }
}

@Composable
private fun OverdueCard(entries: List<Agenda.Entry>, today: LocalDate, onToggle: (Reminder) -> Unit, onOpen: (Reminder) -> Unit) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
    ) {
        Column(Modifier.padding(vertical = 8.dp)) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.ErrorOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("En retard · ${entries.size}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            }
            entries.forEach { e ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onOpen(e.reminder) }
                        .padding(start = 16.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                        Text(
                            e.reminder.title,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(Agenda.overdueLabel(e, today), style = MaterialTheme.typography.bodySmall)
                    }
                    CheckButton(checked = false, onClick = { onToggle(e.reminder) })
                }
            }
        }
    }
}

/** Un jour : la date à gauche, « Dans 5 jours » puis les événements à droite. */
@Composable
private fun DayBlock(day: Agenda.Day, now: LocalDateTime, nowMs: Long, onToggle: (Reminder) -> Unit, onOpen: (Reminder) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val today = now.toLocalDate()
    val isToday = day.date == today
    Row(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Column(Modifier.width(50.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                Agenda.weekdayShort(day.date),
                style = MaterialTheme.typography.labelMedium,
                color = if (isToday) colors.primary else colors.onSurfaceVariant,
            )
            Box(
                Modifier.size(40.dp).background(if (isToday) colors.primary else Color.Transparent, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "${day.date.dayOfMonth}",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = if (isToday) colors.onPrimary else colors.onSurface,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                Agenda.countdown(day.date, today),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = if (isToday) colors.primary else colors.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, top = 2.dp),
            )
            day.entries.forEach { e ->
                EntryCard(e, now, nowMs, tinted = isToday, onToggle = { onToggle(e.reminder) }, onOpen = { onOpen(e.reminder) })
            }
        }
    }
}

@Composable
private fun EntryCard(
    e: Agenda.Entry,
    now: LocalDateTime,
    nowMs: Long,
    tinted: Boolean,
    onToggle: () -> Unit,
    onOpen: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val r = e.reminder
    val past = Agenda.isPast(e, now)
    val accent = when {
        past -> colors.error
        e.allDay -> colors.tertiary
        else -> colors.primary
    }
    Surface(
        onClick = onOpen,
        shape = RoundedCornerShape(16.dp),
        color = if (tinted) colors.primary.copy(alpha = 0.10f) else colors.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(5.dp).fillMaxHeight().background(accent))
            Column(Modifier.weight(1f).padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 4.dp)) {
                Text(
                    r.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = if (past) colors.onSurfaceVariant else colors.onSurface,
                )
                val hint = Agenda.hint(e, now, nowMs)
                Text(
                    Agenda.timeLabel(e) + (hint?.let { " · $it" } ?: ""),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (past) colors.error else colors.onSurfaceVariant,
                )
                if (r.isRecurring || r.remindBeforeMin < 0) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                        if (r.isRecurring) {
                            Icon(Icons.Outlined.Repeat, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                Fmt.recurrence(r.recurrence),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        if (r.remindBeforeMin < 0) {
                            Icon(
                                Icons.Outlined.NotificationsOff,
                                contentDescription = "Sans notification",
                                tint = colors.onSurfaceVariant,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
                if (r.note.isNotBlank()) {
                    Text(
                        r.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            // Seule la prochaine occurrence se coche (les suivantes viennent après).
            if (e.first) CheckButton(checked = false, onClick = onToggle) else Spacer(Modifier.width(12.dp))
        }
    }
}

@Composable
private fun CheckButton(checked: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(
            if (checked) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
            contentDescription = if (checked) "Marquer comme à faire" else "Marquer comme fait",
            tint = if (checked) Color(0xFF2E9D5B) else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// --- Onglets « À faire » et « Terminés » -------------------------------------------------------------------

@Composable
private fun TaskList(
    items: List<Reminder>,
    bottom: Dp,
    header: String?,
    empty: String,
    subtitle: (Reminder) -> String?,
    onToggle: (Reminder) -> Unit,
    onOpen: (Reminder) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = bottom),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (items.isEmpty()) {
            item(key = "empty") {
                Text(
                    empty,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 48.dp),
                )
            }
        } else if (header != null) {
            item(key = "header") {
                Text(
                    header,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 6.dp),
                )
            }
        }
        items(items, key = { it.id }) { r ->
            val sub = subtitle(r)
            Surface(
                onClick = { onOpen(r) },
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth().animateItem(),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 16.dp)) {
                    Column(Modifier.weight(1f).padding(vertical = 12.dp)) {
                        Text(
                            r.title,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                            textDecoration = if (r.done) TextDecoration.LineThrough else null,
                            color = if (r.done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!sub.isNullOrBlank()) {
                            Text(
                                sub,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    CheckButton(checked = r.done, onClick = { onToggle(r) })
                }
            }
        }
    }
}

@Composable
private fun EmptyState(onDictate: () -> Unit, todoCount: Int, onShowTodo: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 40.dp),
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
        if (todoCount > 0) {
            TextButton(onClick = onShowTodo, modifier = Modifier.padding(top = 8.dp)) {
                Text(if (todoCount == 1) "Voir la tâche sans date" else "Voir les $todoCount tâches sans date")
            }
        }
    }
}

@Composable
private fun Banners(
    version: Int,
    update: Updater.State,
    onOpenSettings: () -> Unit,
    onRequestNotifications: () -> Unit,
) {
    RefreshOn(version)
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
