package dev.haven.app.tmdb

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.haven.app.library.HavenDatabase
import dev.haven.app.library.MonitoredMovieEntity
import dev.haven.app.library.MonitoredEpisodeEntity
import java.util.concurrent.Executors

class TmdbActivity : Activity() {
    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var token: EditText
    private lateinit var query: EditText
    private lateinit var status: TextView
    private lateinit var results: LinearLayout
    private var mediaType = TmdbMediaType.MOVIE

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 24, 24, 24) }
        root.addView(TextView(this).apply { text = "TMDB DISCOVERY"; textSize = 24f })
        token = EditText(this).apply {
            hint = "TMDB API Read Access Token"
            setSingleLine(true)
            inputType = 129
            setText(TmdbSettingsStore.load(this@TmdbActivity))
        }
        root.addView(token)
        root.addView(Button(this).apply {
            text = "Save encrypted token"
            setOnClickListener {
                val value = token.text.toString().trim()
                if (value.isBlank()) status.text = "Enter your TMDB Read Access Token."
                else {
                    TmdbSettingsStore.save(this@TmdbActivity, value)
                    status.text = "Token saved encrypted with Android Keystore."
                }
            }
        })
        val typeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        typeRow.addView(Button(this).apply { text = "Movies"; setOnClickListener { mediaType = TmdbMediaType.MOVIE; status.text = "Searching movies." } })
        typeRow.addView(Button(this).apply { text = "TV Shows"; setOnClickListener { mediaType = TmdbMediaType.TV; status.text = "Searching TV shows." } })
        root.addView(typeRow)
        query = EditText(this).apply { hint = "Search TMDB titles"; setSingleLine(true) }
        root.addView(query)
        root.addView(Button(this).apply { text = "Search TMDB"; setOnClickListener { search() } })
        status = TextView(this).apply { text = "Save a TMDB Read Access Token to begin."; setPadding(0, 12, 0, 12) }
        root.addView(status)
        results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(results)
        setContentView(ScrollView(this).apply {
            addView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        })
    }

    private fun search() {
        val term = query.text.toString().trim()
        if (term.isBlank()) { query.error = "Enter a title"; return }
        val accessToken = token.text.toString().trim()
        if (accessToken.isBlank()) { status.text = "Enter and save your TMDB Read Access Token."; return }
        TmdbSettingsStore.save(this, accessToken)
        status.text = "Searching TMDB…"
        executor.execute {
            val result = runCatching { TmdbClient(accessToken).search(term, mediaType) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                result.onSuccess { showResults(it) }
                    .onFailure { status.text = "TMDB search failed: ${it.message ?: "Unknown error"}" }
            }
        }
    }

    private fun showResults(items: List<TmdbTitle>) {
        results.removeAllViews()
        status.text = "Found ${items.size} TMDB result(s)."
        items.forEach { item ->
            val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(8, 12, 8, 12) }
            card.addView(TextView(this).apply {
                text = item.title + (item.year?.let { " ($it)" } ?: "") + "\nTMDB ID: ${item.id}\n\n" + item.overview
                textSize = 14f
            })
            card.addView(Button(this).apply {
                text = if (item.type == TmdbMediaType.MOVIE) "Add movie to Haven" else "Import TV season"
                setOnClickListener { if (item.type == TmdbMediaType.MOVIE) importMovie(item) else askSeason(item) }
            })
            results.addView(card)
        }
    }

    private fun importMovie(item: TmdbTitle) {
        executor.execute {
            val entity = MonitoredMovieEntity(
                id = "tmdb:movie:${item.id}", title = item.title, year = item.year, monitored = true
            )
            val result = runCatching { HavenDatabase.get(this).mediaLibraryDao().insertMovie(entity) }
            runOnUiThread {
                if (!isFinishing && !isDestroyed) status.text =
                    result.fold({ "Added to monitored library: ${item.title}" }, { "Import failed: ${it.message}" })
            }
        }
    }

    private fun askSeason(show: TmdbTitle) {
        val input = EditText(this).apply { hint = "Season number (0 for specials)"; inputType = 2 }
        AlertDialog.Builder(this).setTitle("Import ${show.title} season")
            .setView(input).setNegativeButton("Cancel", null)
            .setPositiveButton("Import") { _, _ ->
                val season = input.text.toString().toIntOrNull()
                if (season == null || season < 0) { status.text = "Enter a valid season number."; return@setPositiveButton }
                importSeason(show, season)
            }.show()
    }

    private fun importSeason(show: TmdbTitle, season: Int) {
        val accessToken = TmdbSettingsStore.load(this)
        status.text = "Loading season episodes…"
        executor.execute {
            val result = runCatching { TmdbClient(accessToken).seasonEpisodes(show.id, season) }
            result.onSuccess { episodes ->
                val entities = episodes.map { episode ->
                    MonitoredEpisodeEntity(
                        id = "tmdb:tv:${show.id}:s${season}:e${episode.episode}",
                        seriesTitle = show.title,
                        season = season,
                        episode = episode.episode,
                        monitored = true,
                        aired = episode.hasAired
                    )
                }
                runCatching { HavenDatabase.get(this).mediaLibraryDao().insertEpisodes(entities) }
                    .onSuccess {
                        runOnUiThread { if (!isFinishing && !isDestroyed) status.text =
                            "Imported ${entities.size} episodes for ${show.title} season $season. Future episodes are saved but not marked aired." }
                    }
                    .onFailure { error ->
                        runOnUiThread { if (!isFinishing && !isDestroyed) status.text = "Season import failed: ${error.message}" }
                    }
            }.onFailure { error ->
                runOnUiThread { if (!isFinishing && !isDestroyed) status.text = "Season lookup failed: ${error.message}" }
            }
        }
    }

    override fun onDestroy() { executor.shutdownNow(); super.onDestroy() }
}
