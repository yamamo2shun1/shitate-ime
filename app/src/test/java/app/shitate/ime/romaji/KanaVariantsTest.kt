package app.shitate.ime.romaji

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KanaVariantsTest {
    @Test fun dakutenToggles() {
        assertEquals('が', KanaVariants.dakuten('か'))
        assertEquals('か', KanaVariants.dakuten('が'))
        assertEquals('ば', KanaVariants.dakuten('ぱ'))
        assertEquals('ゔ', KanaVariants.dakuten('う'))
        assertEquals('ヅ', KanaVariants.dakuten('ッ'))
        assertNull(KanaVariants.dakuten('な'))
    }

    @Test fun handakutenOnlyHa() {
        assertEquals('ぱ', KanaVariants.handakuten('は'))
        assertEquals('ぱ', KanaVariants.handakuten('ば'))
        assertEquals('は', KanaVariants.handakuten('ぱ'))
        assertNull(KanaVariants.handakuten('か'))
    }

    @Test fun smallToggles() {
        assertEquals('っ', KanaVariants.small('つ'))
        assertEquals('つ', KanaVariants.small('っ'))
        assertEquals('ゃ', KanaVariants.small('や'))
        assertEquals('ァ', KanaVariants.small('ア'))
        assertNull(KanaVariants.small('ら'))
    }

    @Test fun cycleThroughForms() {
        assertEquals('ば', KanaVariants.cycle('は'))
        assertEquals('ぱ', KanaVariants.cycle('ば'))
        assertEquals('は', KanaVariants.cycle('ぱ'))
        assertEquals('っ', KanaVariants.cycle('つ'))
        assertEquals('づ', KanaVariants.cycle('っ'))
        assertEquals('つ', KanaVariants.cycle('づ'))
        assertEquals('ぅ', KanaVariants.cycle('う'))
        assertEquals('ゔ', KanaVariants.cycle('ぅ'))
        assertEquals('う', KanaVariants.cycle('ゔ'))
        assertEquals('が', KanaVariants.cycle('か'))
        assertEquals('ゕ', KanaVariants.cycle('が'))
        assertEquals('か', KanaVariants.cycle('ゕ'))
        assertEquals('ぁ', KanaVariants.cycle('あ'))
        assertEquals('あ', KanaVariants.cycle('ぁ'))
        assertNull(KanaVariants.cycle('ん'))
    }
}
