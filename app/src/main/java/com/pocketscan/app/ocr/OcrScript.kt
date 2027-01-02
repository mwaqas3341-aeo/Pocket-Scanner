package com.pocketscan.app.ocr

/**
 * Which writing system the recogniser reads — the "language" setting in Profile.
 *
 * ML Kit does not ship one model that knows every script. Text Recognition v2 is split into five
 * recognisers, each with its own model, and each is a separate downloadable module:
 *
 * | Script | Languages it actually reads |
 * |--------|-----------------------------|
 * | Latin | English, French, German, Spanish, Italian, Portuguese, Dutch, Polish, Turkish, Indonesian, Vietnamese and the rest of the Latin-script family |
 * | Devanagari | Hindi, Marathi, Nepali, Sanskrit, Konkani |
 * | Chinese | Simplified and Traditional Chinese |
 * | Japanese | Japanese |
 * | Korean | Korean |
 *
 * This is why the app cannot promise "22 languages" the way a bundled Tesseract build can: there
 * is no Arabic, Urdu, Persian, Hebrew, Thai, Tamil, Bengali or Cyrillic model on the device at
 * any size ([unsupported] lists them, so the UI can say so instead of failing quietly).
 *
 * The choice is stored by [id] — a stable string, not the enum ordinal — so adding a script later
 * or reordering this file cannot silently change what somebody's phone is set to.
 */
enum class OcrScript(
    /** Stable storage key. Never change an existing one. */
    val id: String,
    /** What the setting is called on screen. */
    val label: String,
    /** One character in the script, used as a visual hint in the picker. */
    val sample: String,
    /** The languages this model reads, in the words of the picker. */
    val languages: String,
    /** The Play services module that delivers it (documentation, and what the download fetches). */
    val module: String
) {
    LATIN(
        id = "latin",
        label = "Latin",
        sample = "Aa",
        languages = "English, French, German, Spanish, Italian, Portuguese, Dutch, Polish, " +
            "Turkish, Indonesian, Vietnamese and most European languages",
        module = "play-services-mlkit-text-recognition"
    ),
    DEVANAGARI(
        id = "devanagari",
        label = "Devanagari",
        sample = "अ",
        languages = "Hindi, Marathi, Nepali, Sanskrit, Konkani",
        module = "play-services-mlkit-text-recognition-devanagari"
    ),
    CHINESE(
        id = "chinese",
        label = "Chinese",
        sample = "字",
        languages = "Simplified and Traditional Chinese",
        module = "play-services-mlkit-text-recognition-chinese"
    ),
    JAPANESE(
        id = "japanese",
        label = "Japanese",
        sample = "あ",
        languages = "Japanese",
        module = "play-services-mlkit-text-recognition-japanese"
    ),
    KOREAN(
        id = "korean",
        label = "Korean",
        sample = "가",
        languages = "Korean",
        module = "play-services-mlkit-text-recognition-korean"
    );

    companion object {

        /** What a fresh install reads — and what almost every receipt, invoice and form is in. */
        val DEFAULT: OcrScript = LATIN

        /** Reads a stored id, falling back to [DEFAULT] for a missing or unknown value. */
        fun fromId(id: String?): OcrScript =
            entries.firstOrNull { script -> script.id == id } ?: DEFAULT

        /**
         * Scripts ML Kit has no on-device model for, listed by the names people use.
         *
         * The app says this out loud in the picker rather than offering a language that would
         * silently produce rubbish: for these, a phone-side model does not exist, and pretending
         * otherwise would be the one thing worse than not supporting them.
         */
        val unsupported: List<String> = listOf(
            "Arabic",
            "Urdu",
            "Persian (Farsi)",
            "Hebrew",
            "Thai",
            "Tamil",
            "Bengali",
            "Greek",
            "Cyrillic (Russian, Ukrainian, Bulgarian)"
        )
    }
}
