package com.rappel.app.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.rappel.app.capture.Draft
import com.rappel.app.data.Fmt
import com.rappel.app.parse.Freq
import com.rappel.app.parse.Recurrence
import java.time.LocalDate
import java.time.LocalTime

/** Formulaire d'édition d'un rappel (utilisé dans la dictée et dans l'agenda). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReminderEditor(
    draft: Draft,
    onChange: (Draft) -> Unit,
    modifier: Modifier = Modifier,
    onPicker: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val today = LocalDate.now()

    fun pickDate() {
        val init = draft.date ?: today
        onPicker(true)
        DatePickerDialog(context, { _, y, m, d ->
            onChange(draft.copy(date = LocalDate.of(y, m + 1, d), noDate = false))
            onPicker(false)
        }, init.year, init.monthValue - 1, init.dayOfMonth).apply {
            setOnCancelListener { onPicker(false) }
            show()
        }
    }

    fun pickTime() {
        val init = draft.time ?: LocalTime.of(9, 0)
        onPicker(true)
        TimePickerDialog(context, { _, h, min ->
            onChange(draft.copy(time = LocalTime.of(h, min), allDay = false, approx = false, date = draft.date ?: today, noDate = false))
            onPicker(false)
        }, init.hour, init.minute, true).apply {
            setOnCancelListener { onPicker(false) }
            show()
        }
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            value = draft.title,
            onValueChange = { onChange(draft.copy(title = it)) },
            label = { Text("Quoi ?") },
            modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )

        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            AssistChip(
                onClick = { pickDate() },
                label = { Text(if (draft.noDate || draft.date == null) "Choisir une date" else Fmt.day(draft.date, today)) },
                leadingIcon = { SmallIcon(Icons.Outlined.CalendarMonth) },
            )
            AssistChip(
                onClick = { pickTime() },
                label = {
                    Text(
                        when {
                            draft.noDate || draft.date == null -> "Heure"
                            draft.allDay || draft.time == null -> "Toute la journée"
                            else -> Fmt.time(draft.time)
                        },
                    )
                },
                leadingIcon = { SmallIcon(Icons.Outlined.Schedule) },
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FilterChip(
                selected = draft.date == today && !draft.noDate,
                onClick = { onChange(draft.copy(date = today, noDate = false)) },
                label = { Text("Aujourd'hui") },
            )
            FilterChip(
                selected = draft.date == today.plusDays(1) && !draft.noDate,
                onClick = { onChange(draft.copy(date = today.plusDays(1), noDate = false)) },
                label = { Text("Demain") },
            )
            FilterChip(
                selected = draft.date != null && !draft.noDate && (draft.allDay || draft.time == null),
                onClick = { onChange(draft.copy(date = draft.date ?: today, allDay = true, time = null, noDate = false)) },
                label = { Text("Journée") },
            )
            FilterChip(
                selected = draft.noDate || draft.date == null,
                onClick = { onChange(draft.copy(date = null, time = null, allDay = false, noDate = true, recurrence = Recurrence.NONE)) },
                label = { Text("Sans date") },
            )
        }

        if (!draft.noDate && draft.date != null) {
            RecurrencePicker(draft, onChange)
            RemindPicker(draft, onChange)
        }

        OutlinedTextField(
            value = draft.note,
            onValueChange = { onChange(draft.copy(note = it)) },
            label = { Text("Note (facultatif)") },
            modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )
    }
}

@Composable
private fun SmallIcon(icon: ImageVector) = Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))

@Composable
private fun RecurrencePicker(draft: Draft, onChange: (Draft) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val date = draft.date ?: LocalDate.now()
    val dayMask = Recurrence.maskOf(date.dayOfWeek)
    val options = listOf(
        "Une seule fois" to Recurrence.NONE,
        "Tous les jours" to Recurrence(Freq.DAILY),
        "En semaine (lun. → ven.)" to Recurrence(Freq.WEEKLY, days = Recurrence.WEEKDAYS_MASK),
        "Chaque ${Fmt.weekday(date.dayOfWeek)}" to Recurrence(Freq.WEEKLY, days = dayMask),
        "Un ${Fmt.weekday(date.dayOfWeek)} sur deux" to Recurrence(Freq.WEEKLY, interval = 2, days = dayMask),
        "Chaque mois (le ${date.dayOfMonth})" to Recurrence(Freq.MONTHLY, monthDay = date.dayOfMonth),
        "Chaque année" to Recurrence(Freq.YEARLY),
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        SmallIcon(Icons.Outlined.Repeat)
        TextButton(onClick = { open = true }) {
            Text("Répéter : " + Fmt.recurrence(draft.recurrence))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (label, rec) ->
                DropdownMenuItem(text = { Text(label) }, onClick = {
                    onChange(draft.copy(recurrence = rec))
                    open = false
                })
            }
        }
    }
}

@Composable
private fun RemindPicker(draft: Draft, onChange: (Draft) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val options = listOf(0, 5, 10, 15, 30, 60, 120, 1440, -1)
    Row(verticalAlignment = Alignment.CenterVertically) {
        SmallIcon(Icons.Outlined.NotificationsActive)
        TextButton(onClick = { open = true }) {
            Text("Me prévenir : " + Fmt.remindBefore(draft.remindBefore).lowercase())
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { m ->
                DropdownMenuItem(text = { Text(Fmt.remindBefore(m)) }, onClick = {
                    onChange(draft.copy(remindBefore = m))
                    open = false
                })
            }
        }
    }
    if (draft.remindBefore in 0 until 1440) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.clickable { onChange(draft.copy(dayBefore = !draft.dayBefore)) },
        ) {
            androidx.compose.material3.Checkbox(checked = draft.dayBefore, onCheckedChange = { onChange(draft.copy(dayBefore = it)) })
            Text("Et la veille, à la même heure", style = MaterialTheme.typography.bodyMedium)
        }
    }
    if (draft.allDay || draft.time == null) {
        Text(
            "Les rappels « toute la journée » sonnent à l'heure choisie dans les réglages.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
