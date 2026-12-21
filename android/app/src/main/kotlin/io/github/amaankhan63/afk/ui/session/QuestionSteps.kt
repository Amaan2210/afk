package io.github.amaankhan63.afk.ui.session

import io.github.amaankhan63.afk.data.protocol.ClientMessage
import io.github.amaankhan63.afk.data.protocol.Pending
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The answer to one of several questions so far: the options picked, or typed [text]. */
data class StepAnswer(val choices: List<Int> = emptyList(), val text: String? = null) {
    val given: Boolean get() = choices.isNotEmpty() || !text.isNullOrBlank()
}

/**
 * Where the user is in a question asked with others ([Pending.Question.several]): [step] is the
 * question shown, or, at the number of questions, the step that checks the answers and submits
 * them. [sent] once the answers went out.
 */
data class StepsState(
    val pendingId: String,
    val step: Int,
    val answers: List<StepAnswer?>,
    val sent: Boolean = false
) {
    /** Whether every question has an answer, so they can be submitted. */
    val complete: Boolean get() = answers.all { it?.given == true }
}

/**
 * The answers to several questions asked together, kept by the screen rather than the card, so
 * the composer can type the answer to the question shown. The questions are answered one step at
 * a time, then all are sent as one.
 */
class QuestionSteps {
    private val mutable = MutableStateFlow<StepsState?>(null)

    /** The steps of the question being answered; another question's are dropped. */
    val state: StateFlow<StepsState?> = mutable.asStateFlow()

    /** The steps of [question], from the first when it is new. */
    fun of(question: Pending.Question): StepsState =
        mutable.value?.takeIf { it.pendingId == question.id }
            ?: StepsState(question.id, 0, List(question.items.size) { null })

    /** Shows step [step] of [question]: one of its questions, or, past the last, the check. */
    fun go(question: Pending.Question, step: Int) {
        mutable.value = of(question).copy(step = step.coerceIn(0, question.items.size))
    }

    /**
     * Records [answer] to the question shown, and moves to the next step when [advance]: a single
     * pick or a typed answer moves on, a multi-select tick does not.
     */
    fun answer(question: Pending.Question, answer: StepAnswer, advance: Boolean) {
        val now = of(question)
        if (now.sent || now.step >= question.items.size) return
        val answers = now.answers.toMutableList().also { it[now.step] = answer }
        val step = if (advance) now.step + 1 else now.step
        mutable.value = now.copy(step = step, answers = answers)
    }

    /** The answers to send, once every question has one; null before. */
    fun toSend(question: Pending.Question): List<ClientMessage.AnswerItem>? {
        val now = of(question)
        if (!now.complete) return null
        return now.answers.map { a ->
            val text = a?.text?.takeIf { it.isNotBlank() }
            if (text != null) {
                ClientMessage.AnswerItem(text = text)
            } else {
                ClientMessage.AnswerItem(choiceIndices = a?.choices.orEmpty().sorted())
            }
        }
    }

    /** Marks [question]'s answers as sent: its card takes no more taps. */
    fun sent(question: Pending.Question) {
        mutable.value = of(question).copy(sent = true)
    }

    /** The question shown at the current step of [question], null at the check step. */
    fun shown(question: Pending.Question): Pending.QuestionItem? =
        question.items.getOrNull(of(question).step)
}

/** A short name for question [index] of [items]: its header, else "Question N". */
internal fun stepName(items: List<Pending.QuestionItem>, index: Int): String =
    items.getOrNull(index)?.header?.takeIf { it.isNotBlank() } ?: "Question ${index + 1}"

/** Whether the composer's text can answer [item]: typed text, a single answer. */
internal val Pending.QuestionItem.takesText: Boolean get() = allowsText && !multiSelect
