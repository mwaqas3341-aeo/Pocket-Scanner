package com.pocketscan.app.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rule behind "I allowed mobile data and the download still waited for Wi-Fi".
 *
 * A queued job keeps the constraint it was created with, so the only thing that makes the switch
 * take effect is replacing that job when the answer changed. Getting this wrong is invisible in
 * the UI — the job simply sits there, looking like nothing is happening.
 */
class UpdateQueueTest {

    @Test
    fun `a job queued for wifi is replaced once mobile data is allowed`() {
        assertTrue(UpdateQueue.needsReplace(queuedAsMetered = false, wanted = true))
    }

    @Test
    fun `a job queued for mobile data is replaced when the consent is withdrawn`() {
        assertTrue(UpdateQueue.needsReplace(queuedAsMetered = true, wanted = false))
    }

    @Test
    fun `an unchanged answer keeps the job, so it is never downloaded twice`() {
        assertFalse(UpdateQueue.needsReplace(queuedAsMetered = false, wanted = false))
        assertFalse(UpdateQueue.needsReplace(queuedAsMetered = true, wanted = true))
    }

    @Test
    fun `no job yet means nothing to replace`() {
        // It is about to be created with the right constraint anyway.
        assertFalse(UpdateQueue.needsReplace(queuedAsMetered = null, wanted = false))
        assertFalse(UpdateQueue.needsReplace(queuedAsMetered = null, wanted = true))
    }

    @Test
    fun `the waiting message matches the constraint that is actually in force`() {
        val onWifi = UpdateQueue.waitingLine(mobileDataAllowed = false)
        val onAnything = UpdateQueue.waitingLine(mobileDataAllowed = true)
        assertTrue(onWifi.contains("Wi-Fi"))
        assertTrue(onWifi.contains("mobile data"))
        assertTrue(onAnything.contains("Mobile data is allowed"))
        assertEquals(false, onAnything.contains("Waiting for Wi-Fi"))
    }
}
