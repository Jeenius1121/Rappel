package com.rappel.app.capture

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.rappel.app.data.Fmt
import com.rappel.app.ui.ReminderEditor

@Composable
fun CaptureScreen(ui: CaptureUi, actions: CaptureActions) {
    val noRipple = remember { MutableInteractionSource() }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.4f))
            .clickable(interactionSource = noRipple, indication = null) {
                if (ui.stage != Stage.EDIT && ui.stage != Stage.TYPING) actions.dismiss()
            },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Surface(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxWidth()
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            tonalElevation = 3.dp,
            shadowElevation = 16.dp,
        ) {
            Column(
                Modifier
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
                    .animateContentSize(),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Rappel",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = actions::openApp) { Text("Agenda") }
                    IconButton(onClick = actions::dismiss) { Icon(Icons.Filled.Close, contentDescription = "Fermer") }
                }
                AnimatedContent(
                    targetState = ui.stage,
                    transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                    label = "stage",
                ) { stage ->
                    when (stage) {
                        Stage.LISTEN -> ListenContent(ui, actions)
                        Stage.ASK_WHAT, Stage.ASK_WHEN, Stage.ASK_TIME -> QuestionContent(ui, actions)
                        Stage.CONFIRM -> ConfirmContent(ui, actions)
                        Stage.TYPING -> TypingContent(ui, actions)
                        Stage.EDIT -> EditContent(ui, actions)
                        Stage.SAVED -> SavedContent(ui)
                        Stage.ERROR -> ErrorContent(ui, actions)
                    }
                }
            }
        }
    }
}

@Composable
private fun MicOrb(listening: Boolean, level: Float, size: Int = 96, onClick: () -> Unit) {
    val primary = MaterialTheme.colorScheme.primary
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size((size * 1.5f).dp)) {
        // L'onde ne s'anime que pendant l'écoute (économise la batterie le reste du temps).
        if (listening) PulseRing(size, level, primary)
        Box(
            Modifier
                .size(size.dp)
                .scale(if (listening) 0.95f + level * 0.12f else 1f)
                .clip(CircleShape)
                .background(primary)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (listening) Icons.Filled.Stop else Icons.Filled.Mic,
                contentDescription = if (listening) "Arrêter" else "Parler",
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size((size * 0.45f).dp),
            )
        }
    }
}

@Composable
private fun PulseRing(size: Int, level: Float, color: Color) {
    val pulse = rememberInfiniteTransition(label = "pulse")
    val ring by pulse.animateFloat(
        initialValue = 1f,
        targetValue = 1.35f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "ring",
    )
    val lvl by animateFloatAsState(1f + level * 0.35f, label = "lvl")
    Box(
        Modifier
            .size(size.dp)
            .scale(ring * lvl)
            .clip(CircleShape)
            .background(color.copy(alpha = 0.18f)),
    )
}

@Composable
private fun ListenContent(ui: CaptureUi, actions: CaptureActions) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            if (ui.listening) "Je t'écoute…" else "Touche le micro pour parler",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(8.dp))
        MicOrb(ui.listening, ui.level, onClick = actions::micTap)
        Text(
            ui.partial.ifBlank { "Ex. : « Faire les courses demain à 18h »\n« Appeler maman dans 2 heures »" },
            style = if (ui.partial.isBlank()) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.headlineSmall,
            color = if (ui.partial.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        )
        TextButton(onClick = actions::type) {
            Icon(Icons.Filled.Keyboard, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Écrire plutôt")
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun DraftSummary(ui: CaptureUi, actions: CaptureActions, showWhen: Boolean) {
    val d = ui.draft
    Column(Modifier.fillMaxWidth().clickable { actions.edit() }.padding(vertical = 4.dp)) {
        Text(
            d.title.ifBlank { "…" },
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
        )
        if (showWhen) {
            Spacer(Modifier.height(6.dp))
            InfoLine(Icons.Outlined.CalendarMonth, d.whenLabel() + if (d.durationMin != null) " · ${Fmt.duration(d.durationMin)}" else "")
            if (d.recurrence.isRecurring) InfoLine(Icons.Outlined.Repeat, Fmt.recurrence(d.recurrence))
            if (d.date != null && !d.noDate) InfoLine(Icons.Outlined.NotificationsActive, Fmt.remindBefore(d.remindBefore))
        }
    }
}

@Composable
private fun InfoLine(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuestionContent(ui: CaptureUi, actions: CaptureActions) {
    val d = ui.draft
    var editing by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        if (ui.stage != Stage.ASK_WHAT) DraftSummary(ui, actions, showWhen = ui.stage == Stage.ASK_TIME)
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                when (ui.stage) {
                    Stage.ASK_WHAT -> "📝 Quel est le rappel ?"
                    Stage.ASK_TIME -> "⏰ À quelle heure ?"
                    else -> "⏰ Pour quand ?"
                },
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            MicOrb(ui.listening, ui.level, size = 44, onClick = actions::micTap)
        }
        if (ui.listening || ui.partial.isNotBlank()) {
            Text(
                ui.partial.ifBlank { "Je t'écoute…" },
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        ui.message?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
        }
        Spacer(Modifier.height(8.dp))
        when (ui.stage) {
            Stage.ASK_WHAT -> {
                var text by remember { mutableStateOf("") }
                val submit = { if (text.isNotBlank()) actions.submitText(text.trim()) }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    placeholder = { Text("Ex. : faire les courses") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { if (it.isFocused) actions.stopListening() },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                )
                if (text.isNotBlank()) {
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                        Button(onClick = { submit() }) { Text("Continuer") }
                    }
                }
            }
            else -> {
                val chips = if (ui.stage == Stage.ASK_TIME && d.date != null) Chips.forTime(d.date) else Chips.forWhen()
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
                    chips.forEach { c -> SuggestionChip(onClick = { actions.chip(c) }, label = { Text(c.label) }) }
                    if (!editing) {
                        SuggestionChip(onClick = { editing = true; actions.stopListening() }, label = { Text("Choisir…") })
                    }
                }
                if (editing) {
                    ReminderEditor(
                        draft = d,
                        onChange = { actions.update(it) },
                        onPicker = { open ->
                            actions.pickerOpened(open)
                            if (!open) actions.afterPick()
                        },
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                        Button(onClick = { actions.afterPick() }, enabled = !d.needsWhen) { Text("Valider") }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConfirmContent(ui: CaptureUi, actions: CaptureActions) {
    val d = ui.draft
    Column(Modifier.fillMaxWidth()) {
        DraftSummary(ui, actions, showWhen = true)
        if (d.approx && d.time != null) {
            Text("Ajuster l'heure :", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chips.around(d.time).forEach { c -> SuggestionChip(onClick = { actions.chip(c) }, label = { Text(c.label) }) }
            }
        }
        val cd = ui.countdown
        if (cd != null) {
            Spacer(Modifier.height(10.dp))
            val progress by animateFloatAsState(cd.toFloat() / ui.countdownTotal, animationSpec = tween(900), label = "cd")
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)))
            Text(
                "Enregistrement dans $cd s… (touche « Modifier » pour changer)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = actions::edit) {
                Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Modifier")
            }
            IconButton(onClick = actions::restart) { Icon(Icons.Filled.Mic, contentDescription = "Recommencer") }
            Spacer(Modifier.weight(1f))
            Button(onClick = actions::save) {
                Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Enregistrer")
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun TypingContent(ui: CaptureUi, actions: CaptureActions) {
    var text by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Column(Modifier.fillMaxWidth()) {
        ui.message?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            label = { Text("Ton rappel") },
            placeholder = { Text("Ex. : dentiste lundi à 14h30") },
            modifier = Modifier.fillMaxWidth().focusRequester(focus).padding(top = 6.dp),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { actions.submitText(text) }),
        )
        Row(Modifier.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = actions::restart) {
                Icon(Icons.Filled.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Dicter")
            }
            Spacer(Modifier.weight(1f))
            Button(onClick = { actions.submitText(text) }, enabled = text.isNotBlank()) { Text("Continuer") }
        }
    }
}

@Composable
private fun EditContent(ui: CaptureUi, actions: CaptureActions) {
    // Hauteur limitée : le formulaire défile et le fond reste visible au-dessus.
    val maxHeight = with(LocalDensity.current) { (LocalWindowInfo.current.containerSize.height * 0.7f).toDp() }
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(max = maxHeight)
            .verticalScroll(rememberScrollState()),
    ) {
        ui.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        ReminderEditor(
            draft = ui.draft,
            onChange = { actions.update(it) },
            onPicker = { actions.pickerOpened(it) },
        )
        Row(Modifier.padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = actions::dismiss) { Text("Annuler") }
            Spacer(Modifier.weight(1f))
            FilledTonalButton(onClick = actions::restart) { Text("Redicter") }
            Button(onClick = actions::save, enabled = ui.draft.title.isNotBlank()) { Text("Enregistrer") }
        }
    }
}

@Composable
private fun SavedContent(ui: CaptureUi) {
    Column(Modifier.fillMaxWidth().padding(vertical = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(
            Icons.Filled.CheckCircle,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(64.dp),
        )
        Text("C'est noté !", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(
            ui.draft.title + "\n" + ui.draft.whenLabel(),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ErrorContent(ui: CaptureUi, actions: CaptureActions) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(ui.message ?: "Oups.", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        MicOrb(false, 0f, size = 72, onClick = actions::micTap)
        Text("Touche pour réessayer", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = actions::type) {
            Icon(Icons.Filled.Keyboard, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Écrire plutôt")
        }
        Spacer(Modifier.height(8.dp))
    }
}

