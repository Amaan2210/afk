package io.github.amaankhan63.afk.ui.session

import io.github.amaankhan63.afk.data.protocol.ClientMessage
import io.github.amaankhan63.afk.data.protocol.Pending
import io.github.amaankhan63.afk.ui.session.chat.answerText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuestionStepsTest {
    private val options = listOf(Pending.Option("Cats"), Pending.Option("Dogs"))
    private val q = Pending.Question(
        id = "q_1",
        text = "Which pet?",
        multiSelect = false,
        allowsText = true,
        options = options,
        header = "Pet",
        more = listOf(
            Pending.QuestionItem(null, "Which toys?", true, false, options),
            Pending.QuestionItem("Name", "What name?", false, true, emptyList())
        )
    )

    @Test fun aPickMovesOnAndATickDoesNot() {
        val steps = QuestionSteps()
        steps.answer(q, StepAnswer(choices = listOf(1)), advance = true)
        assertEquals(1, steps.of(q).step)
        steps.answer(q, StepAnswer(choices = listOf(0, 1)), advance = false)
        assertEquals(1, steps.of(q).step)
        assertNull(steps.toSend(q))

        steps.go(q, 2)
        steps.answer(q, StepAnswer(text = "Rex"), advance = true)
        assertEquals(3, steps.of(q).step) // the check step
        assertNull(steps.shown(q))
        assertEquals(
            listOf(
                ClientMessage.AnswerItem(choiceIndices = listOf(1)),
                ClientMessage.AnswerItem(choiceIndices = listOf(0, 1)),
                ClientMessage.AnswerItem(text = "Rex")
            ),
            steps.toSend(q)
        )
    }

    @Test fun anotherQuestionStartsAfresh() {
        val steps = QuestionSteps()
        steps.answer(q, StepAnswer(choices = listOf(1)), advance = true)
        val next = q.copy(id = "q_2")
        assertEquals(StepsState("q_2", 0, listOf(null, null, null)), steps.of(next))
    }

    @Test fun onceSentNoAnswerChanges() {
        val steps = QuestionSteps()
        steps.sent(q)
        steps.answer(q, StepAnswer(choices = listOf(1)), advance = true)
        assertEquals(0, steps.of(q).step)
        assertTrue(steps.of(q).sent)
        assertFalse(steps.of(q).complete)
    }

    @Test fun goStaysWithinTheSteps() {
        val steps = QuestionSteps()
        steps.go(q, 9)
        assertEquals(3, steps.of(q).step)
        steps.go(q, -1)
        assertEquals(0, steps.of(q).step)
    }

    @Test fun namesAndPlaceholders() {
        assertEquals("Pet", stepName(q.items, 0))
        assertEquals("Question 2", stepName(q.items, 1))
        // Before any step, the first question shows, and it takes a typed answer.
        assertEquals("Your answer to \"Pet\"…", stepPlaceholder(q, null))
        val atToys = StepsState("q_1", 1, listOf(null, null, null))
        assertEquals("Answer the questions above", stepPlaceholder(q, atToys))
        val atCheck = StepsState("q_1", 3, listOf(null, null, null))
        assertEquals("Answer the questions above", stepPlaceholder(q, atCheck))
        val atName = StepsState("q_1", 2, listOf(null, null, null))
        assertEquals("Your answer to \"Name\"…", stepPlaceholder(q, atName))
    }

    @Test fun theCheckStepShowsEachAnswer() {
        val toys = q.items[1]
        assertEquals("Cats, Dogs", answerText(toys, StepAnswer(choices = listOf(1, 0))))
        assertEquals("Rex", answerText(q.items[2], StepAnswer(text = "Rex")))
        assertNull(answerText(toys, null))
    }
}
