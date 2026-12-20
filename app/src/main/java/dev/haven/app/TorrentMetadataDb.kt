package dev.haven.app

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class StoredTorrentRecord(
    val id: String,
    val name: String,
    val filePath: String,
    val v1: String,
    val v2: String,
    val state: String
)

/**
 * Lightweight SQLite metadata store replacing SharedPreferences JSON as the authoritative
 * torrent library database. Zero external dependencies.
 */
class TorrentMetadataDb(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                file_path TEXT NOT NULL,
                v1 TEXT NOT NULL,
                v2 TEXT NOT NULL,
                state TEXT NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        onCreate(db)
    }

    fun loadAll(): List<StoredTorrentRecord> {
        val db = readableDatabase
        val result = mutableListOf<StoredTorrentRecord>()
        db.query(TABLE, null, null, null, null, null, "updated_at ASC").use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow("id")
            val nameIdx = cursor.getColumnIndexOrThrow("name")
            val pathIdx = cursor.getColumnIndexOrThrow("file_path")
            val v1Idx = cursor.getColumnIndexOrThrow("v1")
            val v2Idx = cursor.getColumnIndexOrThrow("v2")
            val stateIdx = cursor.getColumnIndexOrThrow("state")
            while (cursor.moveToNext()) {
                result += StoredTorrentRecord(
                    id = cursor.getString(idIdx),
                    name = cursor.getString(nameIdx),
                    filePath = cursor.getString(pathIdx),
                    v1 = cursor.getString(v1Idx),
                    v2 = cursor.getString(v2Idx),
                    state = cursor.getString(stateIdx)
                )
            }
        }
        return result
    }

    fun upsert(record: StoredTorrentRecord) {
        writableDatabase.insertWithOnConflict(
            TABLE,
            null,
            record.toContentValues(),
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    fun delete(id: String) {
        writableDatabase.delete(TABLE, "id = ?", arrayOf(id))
    }

    fun replaceAll(records: Collection<StoredTorrentRecord>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete(TABLE, null, null)
            records.forEach { record ->
                db.insertWithOnConflict(
                    TABLE,
                    null,
                    record.toContentValues(),
                    SQLiteDatabase.CONFLICT_REPLACE
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun StoredTorrentRecord.toContentValues() = ContentValues().apply {
        put("id", id)
        put("name", name)
        put("file_path", filePath)
        put("v1", v1)
        put("v2", v2)
        put("state", state)
        put("updated_at", System.currentTimeMillis())
    }

    companion object {
        private const val DB_NAME = "haven_torrents.db"
        private const val DB_VERSION = 1
        private const val TABLE = "torrents"
    }
}
