package com.pocketscan.app.update

/**
 * The one rule that decides whether an already-queued download has to be replaced.
 *
 * A download is queued under a unique name per version with `ExistingWorkPolicy.KEEP`, which is
 * what stops the automatic check and the "Update now" button from fetching the same APK twice. The
 * catch is that `KEEP` also keeps the *constraint* it was queued with: a job created while "Use
 * mobile data" was off waits for an unmetered network, and turning the switch on afterwards
 * changes nothing — the old job is still sitting there, still waiting for Wi-Fi. That was the
 * reported bug: mobile data was allowed and the download never started until Wi-Fi appeared.
 *
 * So when the answer has changed, the job is replaced rather than kept. Kept as a pure function so
 * the rule can be unit-tested without WorkManager anywhere near it.
 */
object UpdateQueue {

    /**
     * @param queuedAsMetered how the existing job for this version was queued, or null when there
     *   is no job for it (in which case nothing needs replacing — it will be created now).
     * @param wanted what the answer is now.
     */
    fun needsReplace(queuedAsMetered: Boolean?, wanted: Boolean): Boolean =
        queuedAsMetered != null && queuedAsMetered != wanted

    /** The wording the UI uses while the job is queued but the network does not qualify. */
    fun waitingLine(mobileDataAllowed: Boolean): String = if (mobileDataAllowed) {
        "Waiting for a connection. Mobile data is allowed, so this starts as soon as the phone " +
            "has any network at all."
    } else {
        "Waiting for Wi-Fi. PocketScan never spends mobile data unless you allow it — tap " +
            "\"Use mobile data\" below and this starts immediately."
    }
}
