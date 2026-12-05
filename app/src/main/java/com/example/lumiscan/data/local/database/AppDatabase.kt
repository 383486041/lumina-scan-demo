package com.example.lumiscan.data.local.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.lumiscan.data.local.database.dao.ConvertTaskDao
import com.example.lumiscan.data.local.database.dao.DocumentDao
import com.example.lumiscan.data.local.database.dao.DocumentFormatsDao
import com.example.lumiscan.data.local.database.dao.ExportCacheDao
import com.example.lumiscan.data.local.database.dao.FolderDao
import com.example.lumiscan.data.local.database.dao.IdCardDao
import com.example.lumiscan.data.local.database.dao.LocalFileDao
import com.example.lumiscan.data.local.database.dao.LocalResourceDao
import com.example.lumiscan.data.local.database.dao.PageDao
import com.example.lumiscan.data.local.database.dao.SyncLogDao
import com.example.lumiscan.data.local.database.dao.SyncQueueDao
import com.example.lumiscan.data.local.database.dao.TextExtractDao
import com.example.lumiscan.data.local.database.dao.UploadPartDao
import com.example.lumiscan.data.local.database.dao.UploadTaskDao
import com.example.lumiscan.data.local.database.dao.UserDao
import com.example.lumiscan.data.local.database.entity.ConvertTaskEntity
import com.example.lumiscan.data.local.database.entity.DocumentEntity
import com.example.lumiscan.data.local.database.entity.DocumentFormatsEntity
import com.example.lumiscan.data.local.database.entity.ExportCacheEntity
import com.example.lumiscan.data.local.database.entity.FolderEntity
import com.example.lumiscan.data.local.database.entity.IdCardEntity
import com.example.lumiscan.data.local.database.entity.LocalFileEntity
import com.example.lumiscan.data.local.database.entity.LocalResourceEntity
import com.example.lumiscan.data.local.database.entity.PageEntity
import com.example.lumiscan.data.local.database.entity.SyncLogEntity
import com.example.lumiscan.data.local.database.entity.SyncQueueEntity
import com.example.lumiscan.data.local.database.entity.TextExtractEntity
import com.example.lumiscan.data.local.database.entity.UploadPartEntity
import com.example.lumiscan.data.local.database.entity.UploadTaskEntity
import com.example.lumiscan.data.local.database.entity.UserEntity

/**
 * 应用数据库
 */
@Database(
    entities = [
        DocumentEntity::class,
        FolderEntity::class,
        PageEntity::class,
        LocalFileEntity::class,
        SyncLogEntity::class,
        SyncQueueEntity::class,
        UserEntity::class,
        LocalResourceEntity::class,
        ExportCacheEntity::class,
        TextExtractEntity::class,
        IdCardEntity::class,
        DocumentFormatsEntity::class,
        UploadTaskEntity::class,
        UploadPartEntity::class,
        ConvertTaskEntity::class
    ],
    // Bump version to reset identity hash after entity changes (e.g., LocalFile/Document schema updates)
    // v11: IdCardEntity added cardType, remoteId, syncStatus fields for cloud sync
    // v12: DocumentEntity added docType field for cloud document type recognition
    // v13: DocumentEntity added localFolderId field for local folder classification (independent of cloud sync)
    // v14: IdCardEntity added fileSize field for displaying file size in document list
    // v15: FolderEntity added isSystemFolder, updatedAt, isSynced, cloudUpdatedAt fields for cloud folder sync
    // v16: FolderEntity added color field (String) for folder color customization, synced with cloud
    // v17: DocumentEntity added ocrContent field for text extract documents (doc_type="text")
    // v18: DocumentEntity added wordUrl, excelUrl fields for caching generated Word/Excel OSS URLs
    // v19: UserEntity added uploadKey, uploadKeyExpires fields for API v1.2 upload key caching
    // v20: DocumentFormatsEntity added for caching /documents/:docId/formats API response
    // v21: PageEntity added originalImagePath field for handwriting removal original image storage
    // v22: DocumentEntity added pdfUrl field for caching PDF file local path
    // v23: DocumentEntity added idPhotoId field for id_photo recent document routing
    // v24: Added upload_tasks/upload_parts/convert_tasks for resumable upload and background convert
    version = 24,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun documentDao(): DocumentDao
    abstract fun folderDao(): FolderDao
    abstract fun pageDao(): PageDao
    abstract fun localFileDao(): LocalFileDao
    abstract fun syncLogDao(): SyncLogDao
    abstract fun syncQueueDao(): SyncQueueDao
    abstract fun userDao(): UserDao
    abstract fun localResourceDao(): LocalResourceDao
    abstract fun exportCacheDao(): ExportCacheDao
    abstract fun textExtractDao(): TextExtractDao
    abstract fun idCardDao(): IdCardDao
    abstract fun documentFormatsDao(): DocumentFormatsDao
    abstract fun uploadTaskDao(): UploadTaskDao
    abstract fun uploadPartDao(): UploadPartDao
    abstract fun convertTaskDao(): ConvertTaskDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        /**
         * 数据库迁移 18 → 19
         * 添加上传密钥相关字段到 UserEntity
         */
        private val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(database: SupportSQLiteDatabase) {
                // UserEntity 表迁移：添加 uploadKey 和 uploadKeyExpires 字段
                database.execSQL("ALTER TABLE users ADD COLUMN upload_key TEXT")
                database.execSQL("ALTER TABLE users ADD COLUMN upload_key_expires INTEGER")
            }
        }

        /**
         * 数据库迁移 19 → 20
         * 添加 document_formats_cache 表用于缓存 formats API 响应
         */
        private val MIGRATION_19_20 = object : Migration(19, 20) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("""
                    CREATE TABLE IF NOT EXISTS document_formats_cache (
                        id TEXT NOT NULL PRIMARY KEY,
                        document_id TEXT NOT NULL,
                        title TEXT,
                        doc_type TEXT,
                        page_count INTEGER NOT NULL DEFAULT 0,
                        original_file_url TEXT,
                        pdf_url TEXT,
                        pdf_status TEXT,
                        pdf_file_size INTEGER,
                        word_url TEXT,
                        word_status TEXT,
                        word_file_size INTEGER,
                        excel_url TEXT,
                        excel_status TEXT,
                        excel_file_size INTEGER,
                        pages_json TEXT,
                        updated_at INTEGER NOT NULL DEFAULT 0,
                        cache_expires_at INTEGER NOT NULL DEFAULT 0
                    )
                """.trimIndent())
                database.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_document_formats_cache_document_id ON document_formats_cache(document_id)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_document_formats_cache_cache_expires_at ON document_formats_cache(cache_expires_at)")
            }
        }

        /**
         * 数据库迁移 20 → 21
         * PageEntity 添加 originalImagePath 字段用于手写擦除原图存储
         */
        private val MIGRATION_20_21 = object : Migration(20, 21) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE pages ADD COLUMN originalImagePath TEXT DEFAULT NULL")
            }
        }

        /**
         * 数据库迁移 21 → 22
         * DocumentEntity 添加 pdfUrl 字段用于缓存 PDF 文件本地路径
         */
        private val MIGRATION_21_22 = object : Migration(21, 22) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE documents ADD COLUMN pdfUrl TEXT DEFAULT NULL")
            }
        }

        /**
         * 数据库迁移 22 → 23
         * DocumentEntity 添加 idPhotoId 字段用于保存 id_photo 文档关联ID
         */
        private val MIGRATION_22_23 = object : Migration(22, 23) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE documents ADD COLUMN idPhotoId INTEGER DEFAULT NULL")
            }
        }

        /**
         * 数据库迁移 23 → 24
         * 新增上传任务表（文件级/分片级）和转换任务表
         */
        private val MIGRATION_23_24 = object : Migration(23, 24) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS upload_tasks (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        batch_id TEXT NOT NULL,
                        local_file_id INTEGER,
                        local_path TEXT NOT NULL,
                        file_name TEXT NOT NULL,
                        file_size INTEGER NOT NULL,
                        mime_type TEXT NOT NULL,
                        file_type TEXT NOT NULL,
                        is_multipart INTEGER NOT NULL DEFAULT 0,
                        part_size INTEGER NOT NULL DEFAULT 0,
                        total_parts INTEGER NOT NULL DEFAULT 0,
                        completed_parts INTEGER NOT NULL DEFAULT 0,
                        upload_id TEXT,
                        upload_status TEXT NOT NULL,
                        upload_progress INTEGER NOT NULL DEFAULT 0,
                        retry_count INTEGER NOT NULL DEFAULT 0,
                        max_retry INTEGER NOT NULL DEFAULT 8,
                        next_retry_at INTEGER NOT NULL DEFAULT 0,
                        oss_url TEXT,
                        error_code TEXT,
                        error_message TEXT,
                        created_at INTEGER NOT NULL,
                        updated_at INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                database.execSQL("CREATE INDEX IF NOT EXISTS index_upload_tasks_batch_id ON upload_tasks(batch_id)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_upload_tasks_upload_status ON upload_tasks(upload_status)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_upload_tasks_next_retry_at ON upload_tasks(next_retry_at)")

                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS upload_parts (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        task_id INTEGER NOT NULL,
                        part_index INTEGER NOT NULL,
                        start_offset INTEGER NOT NULL,
                        end_offset INTEGER NOT NULL,
                        part_size INTEGER NOT NULL,
                        part_etag TEXT,
                        part_status TEXT NOT NULL,
                        retry_count INTEGER NOT NULL DEFAULT 0,
                        next_retry_at INTEGER NOT NULL DEFAULT 0,
                        error_message TEXT,
                        updated_at INTEGER NOT NULL,
                        FOREIGN KEY(task_id) REFERENCES upload_tasks(id) ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                database.execSQL("CREATE INDEX IF NOT EXISTS index_upload_parts_task_id ON upload_parts(task_id)")
                database.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_upload_parts_task_id_part_index ON upload_parts(task_id, part_index)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_upload_parts_part_status ON upload_parts(part_status)")

                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS convert_tasks (
                        task_id TEXT NOT NULL PRIMARY KEY,
                        source_tag TEXT NOT NULL,
                        target_format TEXT NOT NULL,
                        status TEXT NOT NULL,
                        source_document_id TEXT,
                        source_url TEXT,
                        progress INTEGER NOT NULL DEFAULT 0,
                        poll_count INTEGER NOT NULL DEFAULT 0,
                        retry_count INTEGER NOT NULL DEFAULT 0,
                        max_retry INTEGER NOT NULL DEFAULT 8,
                        next_poll_at INTEGER NOT NULL DEFAULT 0,
                        result_url TEXT,
                        local_path TEXT,
                        error_code TEXT,
                        error_message TEXT,
                        expire_at INTEGER NOT NULL,
                        notification_sent INTEGER NOT NULL DEFAULT 0,
                        created_at INTEGER NOT NULL,
                        updated_at INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                database.execSQL("CREATE INDEX IF NOT EXISTS index_convert_tasks_status ON convert_tasks(status)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_convert_tasks_next_poll_at ON convert_tasks(next_poll_at)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_convert_tasks_expire_at ON convert_tasks(expire_at)")
            }
        }

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "scanner_database"
                )
                .addMigrations(
                    MIGRATION_18_19,
                    MIGRATION_19_20,
                    MIGRATION_20_21,
                    MIGRATION_21_22,
                    MIGRATION_22_23,
                    MIGRATION_23_24
                )
                .fallbackToDestructiveMigration()
                .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
