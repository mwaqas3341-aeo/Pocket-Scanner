package com.pocketscan.app

import android.content.Context
import com.pocketscan.app.data.DocumentRepository
import com.pocketscan.app.data.db.AppDatabase
import com.pocketscan.app.ocr.MlKitOcrEngine
import com.pocketscan.app.ocr.OcrEngine
import com.pocketscan.app.scan.DocumentProcessor
import com.pocketscan.app.scan.ImageStore
import com.pocketscan.app.scan.PdfExporter
import com.pocketscan.app.stamp.StampStore

/**
 * Hand-rolled DI container — small enough that Hilt would be overkill.
 * Everything is lazy and app-scoped.
 */
class AppContainer(val context: Context) {

    private val appContext: Context = context.applicationContext

    val processor: DocumentProcessor by lazy { DocumentProcessor() }
    val imageStore: ImageStore by lazy { ImageStore(appContext) }
    val pdfExporter: PdfExporter by lazy { PdfExporter(appContext) }
    val database: AppDatabase by lazy { AppDatabase.get(appContext) }

    val ocrEngine: OcrEngine by lazy { MlKitOcrEngine() }

    /** Saved stamps and signatures (files, not rows — no schema change needed). */
    val stampStore: StampStore by lazy { StampStore(appContext) }

    val repository: DocumentRepository by lazy {
        DocumentRepository(
            dao = database.documentDao(),
            imageStore = imageStore,
            processor = processor,
            pdfExporter = pdfExporter
        )
    }
}
