package dev.haven.app.library

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class HavenDatabaseTest {
    private lateinit var context: Context
    private lateinit var database: HavenDatabase
    private lateinit var databaseFile: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        databaseFile = File(context.cacheDir, "haven-test-${System.nanoTime()}.db")
        database = Room.databaseBuilder(context, HavenDatabase::class.java, databaseFile.name)
            .allowMainThreadQueries()
            .build()
        context.getSharedPreferences("haven_media_library", Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    @After
    fun tearDown() {
        database.close()
        databaseFile.delete()
        context.getSharedPreferences("haven_media_library", Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    @Test
    fun moviesAndEpisodesSurviveDatabaseReopen() {
        database.mediaLibraryDao().insertMovie(MonitoredMovieEntity("m1", "Arrival", 2016))
        database.mediaLibraryDao().insertEpisode(MonitoredEpisodeEntity("e1", "Dark", 1, 2))
        database.close()

        database = Room.databaseBuilder(context, HavenDatabase::class.java, databaseFile.name)
            .allowMainThreadQueries()
            .build()

        assertEquals("Arrival", database.mediaLibraryDao().movies().single().title)
        assertEquals("Dark", database.mediaLibraryDao().episodes().single().seriesTitle)
    }

    @Test
    fun duplicateIdsAreIgnored() {
        val dao = database.mediaLibraryDao()
        dao.insertMovie(MonitoredMovieEntity("same", "First", 2020))
        dao.insertMovie(MonitoredMovieEntity("same", "Second", 2021))

        assertEquals(1, dao.movieCount())
        assertEquals("First", dao.movies().single().title)
    }

    @Test
    fun legacyCatalogueMigratesOnceAndPreservesFields() {
        context.getSharedPreferences("haven_media_library", Context.MODE_PRIVATE).edit()
            .putString("movies", """[{"id":"m1","title":"Arrival","year":2016,"monitored":false}]""")
            .putString("episodes", """[{"id":"e1","seriesTitle":"Dark","season":2,"episode":3,"aired":true}]""")
            .commit()

        HavenDatabase.migrateLegacyCatalog(context, database)
        HavenDatabase.migrateLegacyCatalog(context, database)

        val movie = database.mediaLibraryDao().movies().single()
        val episode = database.mediaLibraryDao().episodes().single()
        assertEquals("Arrival", movie.title)
        assertEquals(2016, movie.year)
        assertFalse(movie.monitored)
        assertEquals(2, episode.season)
        assertEquals(3, episode.episode)
        assertEquals(1, database.mediaLibraryDao().movieCount())
        assertEquals(1, database.mediaLibraryDao().episodeCount())
    }

    @Test
    fun malformedLegacyJsonDoesNotMarkMigrationComplete() {
        context.getSharedPreferences("haven_media_library", Context.MODE_PRIVATE).edit()
            .putString("movies", "{not-json")
            .putString("episodes", "[]")
            .commit()

        val result = runCatching { HavenDatabase.migrateLegacyCatalog(context, database) }

        assertTrue(result.isFailure)
        assertFalse(
            context.getSharedPreferences("haven_media_library", Context.MODE_PRIVATE)
                .getBoolean("room_catalog_migrated", false)
        )
        assertEquals(0, database.mediaLibraryDao().movieCount())
    }
}
