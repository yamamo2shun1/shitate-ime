package app.shitate.ime.conversion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnglishWordsTest {
    private val words = EnglishWords.parse(
        """
        # comment
        the	773
        their	650
        there	680
        theory	480
        I'm	600
        Into	bad
        """.trimIndent(),
    )

    @Test fun completesByFrequencyExcludingExact() {
        assertEquals(5, words.size)
        assertEquals(listOf("there", "their", "theory"), words.complete("the", 9))
        assertEquals(listOf("there", "their"), words.complete("the", 2))
        assertEquals(listOf("there"), words.complete("TheR", 9))
        assertEquals(listOf("I'm"), words.complete("i", 9))
        assertEquals(emptyList<String>(), words.complete("", 9))
        assertEquals(emptyList<String>(), words.complete("zz", 9))
    }

    @Test fun appliesTypedCase() {
        assertEquals("there", EnglishWords.applyCase("th", "there"))
        assertEquals("There", EnglishWords.applyCase("Th", "there"))
        assertEquals("THERE", EnglishWords.applyCase("TH", "there"))
        assertEquals("Google", EnglishWords.applyCase("go", "Google"))
        assertEquals("I'm", EnglishWords.applyCase("i", "I'm"))
    }

    @Test fun makesCaseForms() {
        assertEquals(listOf("Goo", "GOO"), EnglishWords.caseForms("goo"))
        assertEquals(listOf("GOO"), EnglishWords.caseForms("Goo"))
        assertEquals(listOf("Goo"), EnglishWords.caseForms("GOO"))
        assertEquals(listOf("Goo", "GOO"), EnglishWords.caseForms("gOo"))
        assertEquals(listOf("A"), EnglishWords.caseForms("a"))   // 2 つの形が同じなら 1 つだけ
        assertEquals(emptyList<String>(), EnglishWords.caseForms("A"))
        assertEquals(listOf("Don't", "DON'T"), EnglishWords.caseForms("don't"))
        assertEquals(emptyList<String>(), EnglishWords.caseForms("12-3"))
        assertEquals(emptyList<String>(), EnglishWords.caseForms(""))
    }

    @Test fun togglesLastCase() {
        assertEquals("hellO", EnglishWords.toggleLastCase("hello"))
        assertEquals("hello", EnglishWords.toggleLastCase("hellO"))
        assertEquals("A", EnglishWords.toggleLastCase("a"))
        assertEquals(null, EnglishWords.toggleLastCase("don'"))
        assertEquals(null, EnglishWords.toggleLastCase(""))
    }

    @Test fun wordChars() {
        assertTrue(EnglishWords.isWordChar('a', false))
        assertTrue(EnglishWords.isWordChar('Z', false))
        assertFalse(EnglishWords.isWordChar('\'', false))
        assertTrue(EnglishWords.isWordChar('\'', true))
        assertFalse(EnglishWords.isWordChar('1', true))
    }

    @Test fun readsTrailingWord() {
        assertEquals("progr", EnglishWords.trailingWord("I like progr"))
        assertEquals("don't", EnglishWords.trailingWord("I don't"))
        assertEquals("quote", EnglishWords.trailingWord("say 'quote"))
        assertEquals("Hello", EnglishWords.trailingWord("Hello"))
        assertEquals("abc", EnglishWords.trailingWord("(abc"))
        assertNull(EnglishWords.trailingWord("hello "))
        assertNull(EnglishWords.trailingWord(""))
        assertNull(EnglishWords.trailingWord("3rd"))
        assertNull(EnglishWords.trailingWord("snake_case"))
        assertNull(EnglishWords.trailingWord("日本語abc"))
        assertEquals("it'", EnglishWords.trailingWord("it'"))
    }
}
