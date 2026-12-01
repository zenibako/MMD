package com.mudita.mmd.samples.hermes

import org.junit.Assert.assertEquals
import org.junit.Test

class SuggestionsTest {
    @Test fun numberedOptionsAreOffered() {
        val reply = "I can do this a few ways:\n\n1. **Rebase** — keeps history linear\n2. Merge\n3. Squash everything into one commit then force-push\n\nWhich do you prefer?"
        assertEquals(listOf("Rebase", "Merge", "3"), suggestReplies(reply))
    }

    @Test fun letteredOptionsWithoutAQuestionMarkNeedAnAsk() {
        assertEquals(listOf("Train", "Bus"), suggestReplies("Pick one:\n\nA) Train\nB) Bus"))
        assertEquals(emptyList<String>(), suggestReplies("Done. Steps I took:\n\n1. Fetched\n2. Built"))
    }

    @Test fun yesNoQuestionsGetYesNo() {
        assertEquals(listOf("Yes", "No"), suggestReplies("The build passed. Should I push it?"))
        assertEquals(listOf("Yes", "No"), suggestReplies("I found 3 files. **Want me to delete them?**"))
        assertEquals(listOf("Yes", "No"), suggestReplies("Would you like me to draft the email?"))
    }

    @Test fun offersToGoOnAddContinue() {
        assertEquals(listOf("Yes", "No", "Continue"), suggestReplies("That's part 1 of 3. Shall I continue?"))
        assertEquals(listOf("Continue"), suggestReplies("Say when, and I'll proceed with the next step?"))
    }

    @Test fun openQuestionsAndStatementsKeepTheDefaults() {
        assertEquals(emptyList<String>(), suggestReplies("What time works for you?"))
        assertEquals(emptyList<String>(), suggestReplies("All done."))
        assertEquals(DEFAULT_SHORTCUTS, quickReplies(emptyList()))
    }

    @Test fun aStoppedTurnOffersContinue() = assertEquals(listOf("Continue"), suggestReplies("", cutOff = true))

    @Test fun atMostFourOptions() {
        val reply = (1..6).joinToString("\n") { "$it. Option $it" } + "\n\nWhich one?"
        assertEquals(listOf("Option 1", "Option 2", "Option 3", "Option 4"), suggestReplies(reply))
    }

    @Test fun theBarKeepsCommandsFirst() =
        assertEquals(listOf("/", "Yes", "No"), shortcutsFor(false, listOf("Yes", "No")))
}
