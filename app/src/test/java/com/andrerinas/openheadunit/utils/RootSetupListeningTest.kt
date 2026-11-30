package com.andrerinas.openheadunit.utils

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RootSetupListeningTest {

    private val header = "  sl  local_address rem_address   st tx_queue rx_queue tr tm->when retrnsmt   uid  timeout inode"

    @Test
    fun `a listening socket on the head unit server port is found in tcp6`() {
        val text = header + "\n" +
            "   3: 00000000000000000000000000000000:149D 00000000000000000000000000000000:0000 0A 00000000:00000000 00:00000000 00000000 10321 0 123456 1 0000000000000000 100 0 0 10 0"
        assertTrue(RootSetup.isListening(text, 5277))
    }

    @Test
    fun `an established connection on that port is not a listener`() {
        val text = header + "\n" +
            "   4: 0100007F:149D 0100007F:C350 01 00000000:00000000 00:00000000 00000000 10321 0 123457 1 0000000000000000 100 0 0 10 0"
        assertFalse(RootSetup.isListening(text, 5277))
    }

    @Test
    fun `another port is not mistaken for it`() {
        val text = header + "\n" +
            "   5: 0100007F:149E 00000000:0000 0A 00000000:00000000 00:00000000 00000000 10321 0 123458 1 0000000000000000 100 0 0 10 0"
        assertFalse(RootSetup.isListening(text, 5277))
    }
}
