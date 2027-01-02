package com.pocketscan.app

import android.content.Context
import com.pocketscan.app.data.DocumentRepository
import com.pocketscan.app.data.db.AppDatabase
import com.pocketscan.app.ocr.MlKitOcrEngine
import com.pocketscan.app.ocr.OcrEngine
import com.pocketscan.app.scan.DocumentProcessor
import com.pocketscan.app.scan.ImageStore
import com.pocketscan.app.scan.PdfExporter
import com.pocketscan.app.backup.DriveApi
import com.pocketscan.app.backup.DriveAuth
import com.pocketscan.app.backup.DriveBackupManager
import com.pocketscan.app.data.AppearancePreferences
import com.pocketscan.app.data.NamePreferences
import com.pocketscan.app.data.OcrLanguagePreferences
import com.pocketscan.app.data.UpdatePreferences
import com.pocketscan.app.logo.AutoLogo
import com.pocketscan.app.logo.LogoPreferences
import com.pocketscan.app.stamp.StampStore

/**
 * Hand-rolled DI container — small enough that Hilt would be overkill.
 * Everything is lazy and app-scoped.
 */
class AppContainer(val context: Context) {

    private val appContext: Context = context.applicationContext

    /**
     * Work that must survive the screen that started it — OCR prefetching, for example, has to
     * keep going while the crop editor is closing.
     */
    val appScope: kotlinx.coroutines.CoroutineScope by lazy {
        kotlinx.coroutines.CoroutineScope(
            kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default
        )
    }

    val processor: DocumentProcessor by lazy { DocumentProcessor() }
    val imageStore: ImageStore by lazy { ImageStore(appContext) }
    val pdfExporter: PdfExporter by lazy { PdfExporter(appContext) }
    val database: AppDatabase by lazy { AppDatabase.get(appContext) }

    /**
     * The recogniser reports whether Play services has delivered the model for the chosen script
     * yet. It reads that choice from [ocrLanguage] on every call, so switching script needs no
     * new engine and no restart.
     */
    val ocrEngine: OcrEngine by lazy { MlKitOcrEngine(appContext) }

    /** Which script the text reader reads (Profile → Text recognition). */
    val ocrLanguage: OcrLanguagePreferences by lazy { OcrLanguagePreferences(appContext) }

    /** Saved stamps and signatures (files, not rows — no schema change needed). */
    val stampStore: StampStore by lazy { StampStore(appContext) }

    /** Google Drive: sign-in, the REST calls, and the backup/restore logic on top. */
    val driveAuth: DriveAuth by lazy { DriveAuth(appContext) }
    val driveApi: DriveApi by lazy { DriveApi { driveAuth.cachedToken() } }

    val repository: DocumentRepository by lazy {
        DocumentRepository(
            dao = database.documentDao(),
            imageStore = imageStore,
            processor = processor,
            pdfExporter = pdfExporter,
            namer = namePreferences
        )
    }

    val driveBackup: DriveBackupManager by lazy {
        DriveBackupManager(appContext, repository, driveApi, stampStore, logoPreferences)
    }

    /** What the update system is allowed to do, as chosen in Profile. */
    val updatePreferences: UpdatePreferences by lazy { UpdatePreferences(appContext) }

    /** Light / dark / follow the phone. */
    val appearance: AppearancePreferences by lazy { AppearancePreferences(appContext) }

    /** "Use this logo on every new scan", remembered across launches. */
    val logoPreferences: LogoPreferences by lazy { LogoPreferences(appContext) }

    /** The automatic logo step, run when a page finishes being cropped. */
    val autoLogo: AutoLogo by lazy { AutoLogo(logoPreferences, stampStore, repository) }

    /** How new scans are named (Profile → File naming). */
    val namePreferences: NamePreferences by lazy { NamePreferences(appContext) }
}
