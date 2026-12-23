package dev.aegis.remote.android.ui.pairing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PairingErrorTest {
    @Test
    fun failureDetailOnlyExposesRecognizedCodes() {
        assertEquals("SSH-7330", "SSH-7330: Pairing setup failed.".toPairingErrorDetail())
        assertEquals("QRP-7101", "Expired (QRP-7101)".toPairingErrorDetail())
        assertNull("internal error in C:\\private\\settings".toPairingErrorDetail())
        assertNull("SSH-73301234".toPairingErrorDetail())
    }
}
