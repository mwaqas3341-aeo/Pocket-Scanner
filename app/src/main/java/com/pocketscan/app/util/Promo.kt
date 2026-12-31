package com.pocketscan.app.util

import android.content.Context

/**
 * The "tell someone about PocketScan" message.
 *
 * Kept here, next to the code that shares it, so the wording in the app and the wording in the
 * release notes cannot drift apart. The link is always the **latest release**, which means the
 * message never goes stale and never has to be edited for a new version.
 */
object Promo {

    const val RELEASES_URL =
        "https://github.com/mwaqas3341-aeo/Pocket-Scanner/releases/latest"

    fun message(): String = """
        PocketScan — a scanner that works without an account, without ads, and without sending
        your documents anywhere.

        Scan a page and it finds the edges and straightens it; add text, a highlight, a signature
        or a logo; then export a proper searchable PDF (or lock it with a password), or back it up
        to your own Google Drive. Turn a photographed table into a Google Sheet. Text recognition
        runs on the phone, so it works in airplane mode.

        No account. No subscription. About 8 MB.

        $RELEASES_URL
    """.trimIndent()

    /** Opens the share sheet with the message above. */
    fun share(context: Context) {
        ShareUtils.shareText(context, message(), "Share PocketScan")
    }
}
