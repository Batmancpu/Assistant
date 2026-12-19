package com.mangoloads.siri

import org.junit.Assert.*
import org.junit.Test

class CorePhraseCorpusTest {
    @Test fun naturalVariantsAndPoliteFormsResolveToTheSameTypedCommand() {
        val corpus = requireNotNull(javaClass.getResourceAsStream("/core-phrases.tsv"))
            .bufferedReader().use { it.readLines().filter(String::isNotBlank) }
        assertEquals(20, corpus.size)
        var count = 0
        for (line in corpus) {
            val phrases = line.split('\t')
            val expected = NativeCommandParser.parse(phrases.first())
            assertNotNull(phrases.first(), expected)
            for (phrase in phrases) {
                for (utterance in listOf(phrase, "please $phrase", "could you please $phrase", "$phrase please")) {
                    assertEquals(utterance, expected, NativeCommandParser.parse(utterance))
                    count++
                }
            }
        }
        assertTrue(count >= 200)
    }
}
