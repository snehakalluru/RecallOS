package com.recallos.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        MemoryItem::class,
        MemoryItemFts::class,
    ],
    version = 3,
    exportSchema = true,
)
@TypeConverters(SourceTypeConverters::class)
abstract class RecallOsDatabase : RoomDatabase() {
    abstract fun memoryItemDao(): MemoryItemDao

    companion object {
        @Volatile
        private var instance: RecallOsDatabase? = null

        fun getInstance(context: Context): RecallOsDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    RecallOsDatabase::class.java,
                    "recallos.db",
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { instance = it }
            }

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE memory_items ADD COLUMN visualCaption TEXT")
                db.execSQL("UPDATE memory_items SET visualCaption = '' WHERE rawOcrText != 'PROCESSING'")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TRIGGER IF EXISTS room_fts_content_sync_memory_items_fts_BEFORE_UPDATE")
                db.execSQL("DROP TRIGGER IF EXISTS room_fts_content_sync_memory_items_fts_BEFORE_DELETE")
                db.execSQL("DROP TRIGGER IF EXISTS room_fts_content_sync_memory_items_fts_AFTER_UPDATE")
                db.execSQL("DROP TRIGGER IF EXISTS room_fts_content_sync_memory_items_fts_AFTER_INSERT")
                db.execSQL("DROP TABLE IF EXISTS memory_items_fts")
                db.execSQL(
                    """
                    CREATE VIRTUAL TABLE IF NOT EXISTS memory_items_fts
                    USING FTS4(
                        rawOcrText TEXT NOT NULL,
                        caption TEXT,
                        visualCaption TEXT,
                        content=`memory_items`
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO memory_items_fts(docid, rawOcrText, caption, visualCaption)
                    SELECT id, rawOcrText, caption, visualCaption FROM memory_items
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_memory_items_fts_BEFORE_UPDATE
                    BEFORE UPDATE ON memory_items BEGIN
                    DELETE FROM memory_items_fts WHERE docid=OLD.rowid;
                    END
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_memory_items_fts_BEFORE_DELETE
                    BEFORE DELETE ON memory_items BEGIN
                    DELETE FROM memory_items_fts WHERE docid=OLD.rowid;
                    END
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_memory_items_fts_AFTER_UPDATE
                    AFTER UPDATE ON memory_items BEGIN
                    INSERT INTO memory_items_fts(docid, rawOcrText, caption, visualCaption)
                    VALUES (NEW.rowid, NEW.rawOcrText, NEW.caption, NEW.visualCaption);
                    END
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_memory_items_fts_AFTER_INSERT
                    AFTER INSERT ON memory_items BEGIN
                    INSERT INTO memory_items_fts(docid, rawOcrText, caption, visualCaption)
                    VALUES (NEW.rowid, NEW.rawOcrText, NEW.caption, NEW.visualCaption);
                    END
                    """.trimIndent()
                )
            }
        }
    }
}
