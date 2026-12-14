package webtor.app

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

internal data class SavedOnlinePlaylist(val id: String, val name: String, val count: Int)
internal data class SavedOnlineEntry(val id: String, val item: OnlineResult)

/** Independent, app-private storage. Existing active queue preferences are untouched. */
internal class OnlinePlaylistStore private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "online_playlists.db", null, 1) {
    companion object {
        @Volatile private var instance: OnlinePlaylistStore? = null
        fun get(context: Context): OnlinePlaylistStore = instance ?: synchronized(this) {
            instance ?: OnlinePlaylistStore(context).also { instance = it }
        }
    }
    override fun onConfigure(db: SQLiteDatabase) { db.setForeignKeyConstraintsEnabled(true) }
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE playlist (id TEXT PRIMARY KEY NOT NULL, name TEXT NOT NULL CHECK(length(trim(name)) BETWEEN 1 AND 200), modified INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE entry (id TEXT PRIMARY KEY NOT NULL, playlist_id TEXT NOT NULL REFERENCES playlist(id) ON DELETE CASCADE, page TEXT NOT NULL CHECK(page LIKE 'https://%'), title TEXT NOT NULL, uploader TEXT NOT NULL, duration INTEGER NOT NULL CHECK(duration >= 0), sort_order INTEGER NOT NULL CHECK(sort_order >= 0), UNIQUE(playlist_id,sort_order))")
        db.execSQL("INSERT INTO playlist(id,name,modified) VALUES('favorites','Favorites',0)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        error("Unsupported playlist schema upgrade: $oldVersion -> $newVersion")
    }
    private inline fun <T> transaction(block: (SQLiteDatabase) -> T): T {
        val db = writableDatabase
        db.beginTransaction()
        try { return block(db).also { db.setTransactionSuccessful() } }
        finally { db.endTransaction() }
    }
    private fun count(db: SQLiteDatabase, id: String): Int =
        db.rawQuery("SELECT COUNT(*) FROM entry WHERE playlist_id=?", arrayOf(id)).use { c ->
            c.moveToFirst(); c.getInt(0)
        }
    private fun touch(db: SQLiteDatabase, id: String) {
        require(db.update("playlist", ContentValues().apply { put("modified", System.currentTimeMillis()) }, "id=?", arrayOf(id)) == 1)
    }
    private fun insert(db: SQLiteDatabase, id: String, item: OnlineResult, order: Int) {
        require(OnlineService.fromPage(item.page) != null && item.page == item.page.trim())
        db.insertOrThrow("entry", null, ContentValues().apply {
            put("id", UUID.randomUUID().toString()); put("playlist_id", id); put("page", item.page)
            put("title", item.title.take(500)); put("uploader", item.uploader.take(250))
            put("duration", item.duration.coerceAtLeast(0L)); put("sort_order", order)
        })
    }
    suspend fun lists(): List<SavedOnlinePlaylist> = withContext(Dispatchers.IO) {
        readableDatabase.rawQuery("SELECT p.id,p.name,COUNT(e.id) FROM playlist p LEFT JOIN entry e ON e.playlist_id=p.id GROUP BY p.id ORDER BY CASE WHEN p.id='favorites' THEN 0 ELSE 1 END,p.modified DESC,p.id", null).use { c ->
            buildList { while(c.moveToNext()) add(SavedOnlinePlaylist(c.getString(0),c.getString(1),c.getInt(2))) }
        }
    }
    suspend fun entries(id: String): List<SavedOnlineEntry> = withContext(Dispatchers.IO) {
        readableDatabase.rawQuery("SELECT id,page,title,uploader,duration FROM entry WHERE playlist_id=? ORDER BY sort_order", arrayOf(id)).use { c ->
            buildList { while(c.moveToNext()) add(SavedOnlineEntry(c.getString(0),OnlineResult(c.getString(1),c.getString(2),c.getString(3),c.getLong(4)))) }
        }
    }
    suspend fun create(name: String, items: List<OnlineResult> = emptyList()): String = withContext(Dispatchers.IO) {
        transaction { db ->
            require(items.size <= OnlinePlaylistPolicy.MAX_ENTRIES)
            val n = db.rawQuery("SELECT COUNT(*) FROM playlist", null).use { c -> c.moveToFirst(); c.getInt(0) }
            require(n < OnlinePlaylistPolicy.MAX_LISTS) { "Playlist limit reached" }
            val id = UUID.randomUUID().toString()
            db.insertOrThrow("playlist", null, ContentValues().apply {
                put("id", id); put("name", OnlinePlaylistPolicy.name(name)); put("modified", System.currentTimeMillis())
            })
            items.forEachIndexed { index, item -> insert(db,id,item,index) }
            id
        }
    }
    suspend fun add(id: String, item: OnlineResult) = withContext(Dispatchers.IO) {
        transaction { db ->
            val exists = db.rawQuery("SELECT 1 FROM entry WHERE playlist_id=? AND page=? LIMIT 1",arrayOf(id,item.page)).use { it.moveToFirst() }
            if (id != OnlinePlaylistPolicy.FAVORITES || !exists) {
                require(count(db,id) < OnlinePlaylistPolicy.MAX_ENTRIES) { "Playlist is full" }
                val order = db.rawQuery("SELECT COALESCE(MAX(sort_order),-1)+1 FROM entry WHERE playlist_id=?", arrayOf(id)).use { c -> c.moveToFirst(); c.getInt(0) }
                insert(db,id,item,order)
            }
            touch(db,id)
        }
    }
    suspend fun rename(id: String, name: String) = withContext(Dispatchers.IO) {
        require(id != OnlinePlaylistPolicy.FAVORITES)
        transaction { db ->
            require(db.update("playlist", ContentValues().apply { put("name", OnlinePlaylistPolicy.name(name)) }, "id=?", arrayOf(id)) == 1)
            touch(db,id)
        }
    }
    suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        require(id != OnlinePlaylistPolicy.FAVORITES)
        transaction { db -> db.delete("playlist","id=?",arrayOf(id)); Unit }
    }
    suspend fun remove(id: String, entry: String) = withContext(Dispatchers.IO) {
        transaction { db -> db.delete("entry","playlist_id=? AND id=?",arrayOf(id,entry)); touch(db,id) }
    }
    suspend fun move(id: String, entry: String, delta: Int) = withContext(Dispatchers.IO) {
        transaction { db ->
            val ids = db.rawQuery("SELECT id FROM entry WHERE playlist_id=? ORDER BY sort_order",arrayOf(id)).use { c ->
                buildList { while(c.moveToNext()) add(c.getString(0)) }
            }
            val moved = OnlinePlaylistPolicy.moved(ids,entry,delta)
            if (moved != ids) {
                val offset = db.rawQuery("SELECT COALESCE(MAX(sort_order),0)+1 FROM entry WHERE playlist_id=?",arrayOf(id)).use { c -> c.moveToFirst(); c.getLong(0) }
                db.execSQL("UPDATE entry SET sort_order=sort_order+? WHERE playlist_id=?", arrayOf<Any>(offset,id))
                moved.forEachIndexed { i, key ->
                    db.update("entry",ContentValues().apply { put("sort_order",i) },"playlist_id=? AND id=?",arrayOf(id,key))
                }
                touch(db,id)
            }
        }
    }
}
