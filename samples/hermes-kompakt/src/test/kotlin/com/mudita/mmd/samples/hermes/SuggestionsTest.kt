package com.mudita.mmd.samples.hermes

import org.junit.Assert.assertEquals
import org.junit.Test

class QuickRepliesTest {
    @Test fun numberedOptionsGiveTheirNumbers() {
        val reply = "I can do this a few ways:\n\n1. **Rebase** — keeps history linear\n2. Merge\n3. Squash\n\nWhich do you prefer?"
        assertEquals(listOf("1", "2", "3"), quickReplies(reply))
    }

    @Test fun letteredOptionsGiveLetters() = assertEquals(listOf("A", "B"), quickReplies("Pick one:\n\nA) Train\nB) Bus"))

    @Test fun aListThatAsksNothingIsntOptions() =
        assertEquals(listOf("Continue"), quickReplies("Done. Steps I took:\n\n1. Fetched\n2. Built"))

    @Test fun questionsGetYesNo() {
        assertEquals(listOf("Yes", "No"), quickReplies("The build passed. Should I push it?"))
        assertEquals(listOf("Yes", "No"), quickReplies("I found 3 files. **Want me to delete them?**"))
        assertEquals(listOf("Yes", "No"), quickReplies("What time works for you?"))
    }

    @Test fun failuresGetRetry() = assertEquals(listOf(RETRY_SHORTCUT), quickReplies("Should I?", failed = true))

    @Test fun everythingElseGetsContinue() = assertEquals(listOf("Continue"), quickReplies("All done."))

    @Test fun noReplyYetKeepsTheDefaults() = assertEquals(DEFAULT_SHORTCUTS, quickReplies(null))

    @Test fun atMostFiveNumbers() {
        val reply = (1..8).joinToString("\n") { "$it. Option $it" } + "\n\nWhich one?"
        assertEquals(listOf("1", "2", "3", "4", "5"), quickReplies(reply))
    }

    @Test fun theBarKeepsCommandsFirst() = assertEquals(listOf("/", "Yes", "No"), shortcutsFor(false, listOf("Yes", "No")))
}

class ClarifyShortcutsTest {
    private fun q(choices: List<String>, multi: Boolean = false) =
        Clarification(ClarifyTarget("s", "p", 1), "Which?", choices, multi)

    @Test fun shortChoicesShowAsThemselvesLongOnesByNumber() =
        assertEquals(
            listOf("Train" to "Train", "2" to "The overnight bus via Albany and Utica"),
            choiceShortcuts(q(listOf("Train", "The overnight bus via Albany and Utica"))),
        )

    @Test fun multiSelectIsAnsweredOnItsCard() = assertEquals(emptyList<Pair<String, String>>(), choiceShortcuts(q(listOf("a", "b"), multi = true)))

    @Test fun answersCarryTheGenerationAndTheText() =
        assertEquals(mapOf("execution_generation" to 1L, "answer" to "Train"), ClarifyTarget("s", "p", 1).answerBody("Train"))
}
