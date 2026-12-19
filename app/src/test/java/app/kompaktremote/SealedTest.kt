package app.kompaktremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** Security check-up 2026-11-12, SEC-1: the Apple TV key is sealed on the phone, and nothing breaks where it can't be. */
class SealedTest {
    @Test fun aKeySavedPlainBeforeStillReads() {
        assertEquals("c2VlZA==", Sealed.open("c2VlZA=="))
        assertEquals("", Sealed.open(null))
    }

    @Test fun anUnreadableSealedKeyReadsAsEmpty() {
        assertEquals("", Sealed.open("s1:bm90:bm90"))
    }

    @Test fun withNoKeystoreNothingIsLostOrChanged() {
        assertEquals("c2VlZA==", Sealed.seal("c2VlZA=="))
        assertFalse(Sealed.isSealed(Sealed.seal("c2VlZA==")))
        assertNull(Sealed.migrate("c2VlZA=="))
    }
}
