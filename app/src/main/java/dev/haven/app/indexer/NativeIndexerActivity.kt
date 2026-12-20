package dev.haven.app.indexer

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class NativeIndexerActivity : Activity() {
    private lateinit var root: LinearLayout
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 24, 24, 24) }
        root.addView(TextView(this).apply { text = "NATIVE INDEXERS"; textSize = 24f })
        root.addView(TextView(this).apply {
            text = "Import Cardigann YAML definitions and manage your local catalogue. Search execution is not enabled for every definition yet."
            textSize = 14f; setPadding(0, 8, 0, 16)
        })
        root.addView(Button(this).apply { text = "＋ Import Cardigann YAML"; setOnClickListener { openDefinitionPicker() } })
        status = TextView(this).apply { setPadding(0, 12, 0, 12) }
        root.addView(status)
        setContentView(ScrollView(this).apply {
            addView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        })
        render()
    }

    private fun openDefinitionPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/yaml", "application/x-yaml", "text/yaml", "text/plain", "application/octet-stream"))
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        startActivityForResult(intent, REQUEST_DEFINITIONS)
    }

    @Deprecated("Deprecated by Android; retained for compatibility with the platform Activity API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_DEFINITIONS || resultCode != RESULT_OK || data == null) return
        val uris = mutableListOf<Uri>()
        data.clipData?.let { clip -> for (i in 0 until clip.itemCount) uris += clip.getItemAt(i).uri }
        data.data?.let { if (uris.isEmpty()) uris += it }
        var imported = 0
        val errors = mutableListOf<String>()
        uris.forEach { uri ->
            runCatching {
                val source = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    ?: throw IllegalArgumentException("Cannot read selected file")
                val definition = CardigannDefinitionParser().parse(source)
                NativeIndexerCatalog.put(this, source, definition)
                imported++
            }.onFailure { errors += (it.message ?: it.javaClass.simpleName) }
        }
        status.text = "Imported $imported definition(s)." + if (errors.isEmpty()) "" else "\nSkipped: " + errors.joinToString("; ")
        render()
    }

    private fun render() {
        root.removeViews(4, (root.childCount - 4).coerceAtLeast(0))
        val entries = NativeIndexerCatalog.all(this)
        if (entries.isEmpty()) {
            root.addView(TextView(this).apply { text = "No definitions imported yet. Choose YAML files from Prowlarr/Jackett definitions."; setPadding(0, 12, 0, 12) })
            return
        }
        root.addView(TextView(this).apply { text = "INSTALLED DEFINITIONS (" + entries.size + ")"; textSize = 16f; setPadding(0, 8, 0, 8) })
        entries.forEach { entry ->
            val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(12, 10, 12, 10) }
            card.addView(TextView(this).apply { text = entry.definition.name; textSize = 17f })
            card.addView(TextView(this).apply {
                text = entry.definition.type + " • " + entry.definition.language + " • " + entry.definition.id + "\n" +
                    if (entry.definition.unsupportedFeatures.isEmpty()) "Parser features: supported subset" else "Needs additional support: " + entry.definition.unsupportedFeatures.joinToString()
                textSize = 12f; setPadding(0, 4, 0, 4)
            })
            card.addView(CheckBox(this).apply {
                text = "Enabled"; isChecked = entry.enabled
                setOnCheckedChangeListener { _, checked -> NativeIndexerCatalog.setEnabled(this@NativeIndexerActivity, entry.definition.id, checked) }
            })
            card.addView(Button(this).apply { text = "Remove"; setOnClickListener { NativeIndexerCatalog.remove(this@NativeIndexerActivity, entry.definition.id); render() } })
            root.addView(card)
        }
    }

    companion object { private const val REQUEST_DEFINITIONS = 4201 }
}
