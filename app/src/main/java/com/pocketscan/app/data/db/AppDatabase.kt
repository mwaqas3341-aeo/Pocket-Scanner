package com.pocketscan.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [DocumentEntity::class, PageEntity::class, FolderEntity::class],
    version = 4,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun documentDao(): DocumentDao

    companion object {

        /**
         * v2 adds the per-page OCR text layer columns (`ocrText`, `ocrWords`,
         * `ocrSourcePath`). Note that v1 already had `ocrText`; the ALTERs are
         * guarded so the migration is safe regardless.
         */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                runCatching {
                    db.execSQL("ALTER TABLE pages ADD COLUMN ocrWords TEXT")
                }
                runCatching {
                    db.execSQL("ALTER TABLE pages ADD COLUMN ocrSourcePath TEXT")
                }
            }
        }

        /**
         * v3 adds the manual equaliser columns. Written as plain ALTERs with NOT NULL
         * DEFAULT 0 so existing rows keep working; if a column somehow already exists
         * the guard swallows the error and the schema is left alone.
         */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                runCatching {
                    db.execSQL("ALTER TABLE pages ADD COLUMN brightness INTEGER NOT NULL DEFAULT 0")
                }
                runCatching {
                    db.execSQL("ALTER TABLE pages ADD COLUMN contrast INTEGER NOT NULL DEFAULT 0")
                }
                runCatching {
                    db.execSQL("ALTER TABLE pages ADD COLUMN detail INTEGER NOT NULL DEFAULT 0")
                }
            }
        }

        /**
         * v4 adds the trash (`documents.deletedAt`), folders (`folders` + `documents.folderId`).
         * Both columns are nullable and added without a default, which is exactly how Room
         * describes them, so an upgraded database validates against a fresh one.
         */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                runCatching {
                    db.execSQL("ALTER TABLE documents ADD COLUMN folderId TEXT")
                }
                runCatching {
                    db.execSQL("ALTER TABLE documents ADD COLUMN deletedAt INTEGER")
                }
                runCatching {
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS folders (" +
                            "id TEXT NOT NULL, " +
                            "name TEXT NOT NULL, " +
                            "createdAt INTEGER NOT NULL, " +
                            "sortOrder INTEGER NOT NULL, " +
                            "driveFolderId TEXT, " +
                            "PRIMARY KEY(id))"
                    )
                }
            }
        }

        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "pocketscan.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { instance = it }
            }
    }
}
