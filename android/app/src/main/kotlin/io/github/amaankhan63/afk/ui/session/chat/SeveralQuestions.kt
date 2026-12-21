package io.github.amaankhan63.afk.ui.session.chat

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.amaankhan63.afk.data.protocol.Pending
import io.github.amaankhan63.afk.ui.session.StepAnswer
import io.github.amaankhan63.afk.ui.session.StepsState
import io.github.amaankhan63.afk.ui.session.stepName
import io.github.amaankhan63.afk.ui.session.takesText
import io.github.amaankhan63.afk.ui.theme.LocalAfkPalette

/**
 * What the card for several questions asked together needs from the screen, which keeps their
 * answers so the composer can type one. [state] is where the user is; [focusComposer] is null
 * without a composer, and then no question offers a typed answer.
 */
class StepsCard(
    val state: StepsState?,
    val go: (question: Pending.Question, step: Int) -> Unit,
    val answer: (question: Pending.Question, answer: StepAnswer, advance: Boolean) -> Unit,
    val submit: (question: Pending.Question) -> Boolean,
    val cancel: () -> Unit,
    val focusComposer: (() -> Unit)?
)

/**
 * Several questions asked together, one step each, then a step that checks the answers and sends
 * them as one. A tab per question (ticked once answered) and one for Submit move between steps. A
 * single pick moves on; a question that takes several moves on through Next; a typed answer comes
 * from the composer, through "Other…". Once sent, nothing takes a tap.
 */
@Composable
internal fun SeveralQuestions(question: Pending.Question, card: StepsCard) {
    val items = question.items
    val state = card.state?.takeIf { it.pendingId == question.id }
        ?: StepsState(question.id, 0, List(items.size) { null })
    val enabled = !state.sent
    StepTabs(items, state, enabled) { card.go(question, it) }
    val item = items.getOrNull(state.step)
    if (item == null) {
        CheckAnswers(items, state, enabled, onCancel = card.cancel) { card.submit(question) }
    } else {
        Step(question, item, state, enabled, card)
    }
}

@Composable
private fun StepTabs(
    items: List<Pending.QuestionItem>,
    state: StepsState,
    enabled: Boolean,
    onGo: (Int) -> Unit
) {
    val amber = LocalAfkPalette.current.amber
    val colors = FilterChipDefaults.filterChipColors(
        selectedContainerColor = amber,
        selectedLabelColor = MaterialTheme.colorScheme.surface
    )
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        val names = items.indices.map { i ->
            stepName(items, i) + if (state.answers[i]?.given == true) " ✓" else ""
        } + "Submit"
        names.forEachIndexed { i, name ->
            FilterChip(
                selected = i == state.step,
                onClick = { onGo(i) },
                label = { Text(name) },
                enabled = enabled,
                colors = colors
            )
        }
    }
}

@Composable
private fun Step(
    question: Pending.Question,
    item: Pending.QuestionItem,
    state: StepsState,
    enabled: Boolean,
    card: StepsCard
) {
    val type = MaterialTheme.typography
    val given = state.answers[state.step]
    val ticked = given?.choices.orEmpty()
    Text(
        "Question ${state.step + 1} of ${question.items.size}",
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = type.labelSmall
    )
    Text(item.text, fontWeight = FontWeight.SemiBold, style = type.bodyMedium)
    item.options.forEachIndexed { index, option ->
        val multi = item.multiSelect
        Choice(
            label = option.label,
            description = option.description,
            recommended = option.recommended,
            checked = if (multi) index in ticked else null,
            picked = !multi && index in ticked && given?.text == null,
            enabled = enabled,
            lead = { if (multi) Checkbox(index in ticked, null) else Number(index + 1) },
            onClick = {
                if (multi) {
                    val next = if (index in ticked) ticked - index else ticked + index
                    card.answer(question, StepAnswer(choices = next), false)
                } else {
                    card.answer(question, StepAnswer(choices = listOf(index)), true)
                }
            }
        )
    }
    val focus = card.focusComposer
    if (item.takesText && focus != null) {
        val typed = given?.text
        Choice(
            label = typed ?: "Other…",
            description = if (typed != null) "Your answer" else null,
            picked = typed != null,
            enabled = enabled,
            lead = { Number(item.options.size + 1) },
            onClick = focus
        )
    }
    if (item.multiSelect) {
        Button(
            onClick = { card.go(question, state.step + 1) },
            enabled = enabled && ticked.isNotEmpty()
        ) { Text("Next") }
    }
}

/** Each question with its answer, then Cancel, which closes them, and Submit, which sends. */
@Composable
private fun CheckAnswers(
    items: List<Pending.QuestionItem>,
    state: StepsState,
    enabled: Boolean,
    onCancel: () -> Unit,
    onSubmit: () -> Unit
) {
    val type = MaterialTheme.typography
    val colors = MaterialTheme.colorScheme
    Text("Check your answers", fontWeight = FontWeight.SemiBold, style = type.bodyMedium)
    items.forEachIndexed { i, item ->
        val answer = answerText(item, state.answers[i])
        Column {
            Text(item.text, color = colors.onSurfaceVariant, style = type.labelSmall)
            Text(
                answer ?: "Not answered",
                color = if (answer == null) colors.error else colors.onSurface,
                style = type.bodySmall
            )
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onCancel, Modifier.weight(1f), enabled = enabled) { Text("Cancel") }
        Button(onSubmit, Modifier.weight(1f), enabled = enabled && state.complete) {
            Text("Submit")
        }
    }
}

/** An answer as the check step shows it: the typed text, or the options picked; null if none. */
internal fun answerText(item: Pending.QuestionItem, answer: StepAnswer?): String? {
    val text = answer?.text?.takeIf { it.isNotBlank() }
    if (text != null) return text
    val labels = answer?.choices.orEmpty().sorted().mapNotNull { item.options.getOrNull(it)?.label }
    return labels.takeIf { it.isNotEmpty() }?.joinToString(", ")
}
