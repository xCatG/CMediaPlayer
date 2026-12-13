package com.cattailsw.mediaplayer

import org.junit.Assert.*
import org.junit.Test

class CastTicketTest {
    @Test fun waitsForBothLoadAcknowledgementAndMatchingRemoteStatus() {
        val transfer = CastTicket("new")
        assertEquals(CastMatch.WAIT, transfer.observe("new"))
        transfer.accepted = true
        assertEquals(CastMatch.WAIT, transfer.observe("earlier"))
        assertEquals(CastMatch.WAIT, transfer.observe(null))
        assertFalse(transfer.active)
        assertEquals(CastMatch.OWN, transfer.observe("new"))
        assertTrue(transfer.active)
        assertEquals(CastMatch.REPLACED, transfer.observe("someone-else"))
    }

    @Test fun repeatOfSameUrlDoesNotReuseEarlierPositionOrRequest() {
        val old = CastTicket("first")
        val next = CastTicket("second")
        old.accepted = true
        assertEquals(CastMatch.OWN, old.observe("first"))
        next.accepted = true
        assertEquals(CastMatch.WAIT, next.observe("first"))
        assertFalse(next.active)
    }
}
