package dev.haven.app.library

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import org.json.JSONArray

@Entity(tableName = "monitored_movies")
data class MonitoredMovieEntity(
    @PrimaryKey val id: String,
    val title: String,
    val year: Int?,
    val monitored: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "monitored_episodes")
data class MonitoredEpisodeEntity(
    @PrimaryKey val id: String,
    val seriesTitle: String,
    val season: Int,
    val episode: Int,
    val monitored: Boolean = true,
    val aired: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
)

@Dao
interface MediaLibraryDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertMovie(movie: MonitoredMovieEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertEpisode(episode: MonitoredEpisodeEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertMovies(movies: List<MonitoredMovieEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertEpisodes(episodes: List<MonitoredEpisodeEntity>)

    @Query("SELECT * FROM monitored_movies ORDER BY title COLLATE NOCASE")
    fun movies(): List<MonitoredMovieEntity>

    @Query("SELECT * FROM monitored_episodes ORDER BY seriesTitle COLLATE NOCASE, season, episode")
    fun episodes(): List<MonitoredEpisodeEntity>

    @Query("SELECT COUNT(*) FROM monitored_movies")
    fun movieCount(): Int

    @Query("SELECT COUNT(*) FROM monitored_episodes")
    fun episodeCount(): Int
}

@Database(
    entities = [MonitoredMovieEntity::class, MonitoredEpisodeEntity::class],
    version = 1,
    exportSchema = false
)
abstract class HavenDatabase : RoomDatabase() {
    abstract fun mediaLibraryDao(): MediaLibraryDao

    companion object {
        @Volatile private var INSTANCE: HavenDatabase? = null

        fun get(context: Context): HavenDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    HavenDatabase::class.java,
                    "haven-library.db"
                ).build().also { INSTANCE = it }
            }

        /**
         * One-time, idempotent import from the previous SharedPreferences JSON catalogue.
         * The completion marker is written only after the database transaction succeeds.
         */
        fun migrateLegacyCatalog(context: Context, database: HavenDatabase) {
            val prefs = context.getSharedPreferences("haven_media_library", Context.MODE_PRIVATE)
            if (prefs.getBoolean("room_catalog_migrated", false)) return

            val movies = parseArray(prefs.getString("movies", "[]")).mapNotNull { item ->
                val id = item.optString("id").takeIf(String::isNotBlank) ?: return@mapNotNull null
                val title = item.optString("title").trim().takeIf(String::isNotBlank) ?: return@mapNotNull null
                MonitoredMovieEntity(
                    id = id,
                    title = title,
                    year = if (item.isNull("year")) null else item.optInt("year"),
                    monitored = item.optBoolean("monitored", true)
                )
            }
            val episodes = parseArray(prefs.getString("episodes", "[]")).mapNotNull { item ->
                val id = item.optString("id").takeIf(String::isNotBlank) ?: return@mapNotNull null
                val series = item.optString("seriesTitle").trim().takeIf(String::isNotBlank) ?: return@mapNotNull null
                val season = item.optInt("season", -1)
                val episode = item.optInt("episode", -1)
                if (season < 0 || episode < 1) return@mapNotNull null
                MonitoredEpisodeEntity(
                    id = id,
                    seriesTitle = series,
                    season = season,
                    episode = episode,
                    monitored = item.optBoolean("monitored", true),
                    aired = item.optBoolean("aired", true)
                )
            }

            database.runInTransaction {
                database.mediaLibraryDao().insertMovies(movies)
                database.mediaLibraryDao().insertEpisodes(episodes)
            }
            check(prefs.edit().putBoolean("room_catalog_migrated", true).commit()) {
                "Could not save the legacy catalogue migration marker"
            }
        }

        private fun parseArray(raw: String?): List<org.json.JSONObject> {
            val array = JSONArray(raw ?: "[]")
            return (0 until array.length()).mapNotNull { index ->
                val item = array.opt(index)
                when (item) {
                    is org.json.JSONObject -> item
                    org.json.JSONObject.NULL -> null
                    else -> throw IllegalArgumentException("Legacy catalogue entry at index $index is not an object")
                }
            }
        }
    }
}
