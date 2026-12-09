package io.github.kafeg.inkpeek.ui

import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.widget.LinearLayout
import io.github.kafeg.inkpeek.Prefs
import io.github.kafeg.inkpeek.R
import io.github.kafeg.inkpeek.packs.Component
import io.github.kafeg.inkpeek.packs.Packs
import io.github.kafeg.inkpeek.stardict.Catalog
import io.github.kafeg.inkpeek.stardict.DocumentImport
import io.github.kafeg.inkpeek.stardict.Importer
import io.github.kafeg.inkpeek.stardict.Library
import io.github.kafeg.inkpeek.stardict.StarDict
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Languages: InkPeek's language packs, translation (the answers' language, the offline method), StarDict dictionaries. */
class LanguagesSettings(private val a: MainActivity) {
    private val prefs get() = a.prefs
    private lateinit var packList: LinearLayout
    private lateinit var ownList: LinearLayout
    private lateinit var folderBox: LinearLayout
    private var manifest: List<Component> = emptyList()
    private var manifestError: String? = null

    fun build(t: LinearLayout) {
        val packs = Ink.vertical(a)
        val translation = Ink.vertical(a)
        val other = Ink.vertical(a)
        val tabs = listOf(
            Triple("other", a.getString(R.string.lang_own_tab), other),
            Triple("packs", a.getString(R.string.lang_packs), packs),
            Triple("translation", a.getString(R.string.lang_translation), translation)
        )
        a.tabPick["lang"] = Rows.subTabs(a, t, tabs, a.open["lang"] ?: "other") { a.open["lang"] = it }
        buildPacks(packs)
        buildTranslation(translation)
        buildOther(other)
        loadManifest()
    }

    // --- InkPeek ---
    private fun buildPacks(t: LinearLayout) {
        t.addView(Rows.heading(a, a.getString(R.string.packs_title), first = true))
        t.addView(Rows.note(a, a.getString(R.string.packs_source_d)))
        packList = Ink.vertical(a); t.addView(packList)
        t.addView(Rows.buttons(a, a.getString(R.string.packs_get) to { a.startActivity(Intent(a, PacksActivity::class.java)) }))
    }

    /** The answers' language (as the app's by default) and the offline method with its models, on this tab. */
    private fun buildTranslation(t: LinearLayout) {
        val names = Prefs.ANSWERS.map { Ink.ownName(it) }
        val answers = listOf("") + Prefs.ANSWERS
        t.addView(Rows.choice(a, a.getString(R.string.ans_lang), a.getString(R.string.ans_lang_d),
            listOf(a.getString(R.string.ans_lang_same)) + names, answers.indexOf(prefs.answerPick).coerceAtLeast(0)) {
            if (prefs.answerPick != answers[it]) { prefs.answerPick = answers[it]; a.refreshStatus(); refreshPacks() } }.apply {
            (layoutParams as LinearLayout.LayoutParams).topMargin = Ink.dp(a, 4) })
        studyBox = Ink.vertical(a).also { t.addView(it) }
        t.addView(Rows.heading(a, a.getString(R.string.mt_t)))
        pane = MethodPane(a, Ink.vertical(a).also { t.addView(it) })
    }

    private fun loadManifest() {
        refreshPacks()
        a.launch {
            val packs = prefs.packs
            val r = withContext(Dispatchers.IO) { runCatching { packs.list() } }
            // Offline: the list received last time, so what is installed can still be seen and removed.
            manifest = r.getOrNull() ?: withContext(Dispatchers.IO) { packs.cachedList() }.orEmpty()
            manifestError = r.exceptionOrNull()?.let { e -> if (e is java.net.UnknownHostException || e is java.net.SocketTimeoutException || e is java.net.ConnectException)
                a.getString(R.string.lang_no_net) else a.getString(R.string.lang_no_list, e.message ?: e.javaClass.simpleName) }
            refreshPacks()
        }
    }

    private var pane: MethodPane? = null
    private var studyBox: LinearLayout? = null

    /**
     * The language you learn for the current answer language: Off or one language with a pack answer → it; one whose pack
     * is not installed is listed dimmed with "no pack" (Packs downloads it) and cannot be picked.
     */
    private fun refreshStudy() {
        val box = studyBox ?: return
        box.removeAllViews()
        val ans = prefs.answerCode; val installed = prefs.packs.installedPairs()
        val offered = io.github.kafeg.inkpeek.Study.offered(ans, Packs.pairs(manifest) + installed).sortedBy { a.langName(it) }
        val title = a.getString(R.string.study_t, a.langName(ans))
        if (offered.isEmpty()) { box.addView(Rows.info(a, null, title, a.getString(R.string.study_none, a.langName(ans)))); return }
        val codes = listOf<String?>(null) + offered
        val names = listOf(a.getString(R.string.mt_off_t)) + offered.map { x -> a.langName(x).replaceFirstChar { it.uppercase() } +
            if ((ans to x) in installed) "" else " — " + a.getString(R.string.study_no_pack, Ink.pair(a, ans, x)) }
        box.addView(Rows.choice(a, title, a.getString(R.string.study_d), names, codes.indexOf(prefs.study(ans)).coerceAtLeast(0),
            { codes[it] == null || (ans to codes[it]) in installed }) { prefs.setStudy(ans, codes[it]); refreshStudy() })
    }

    /** The methods with what they need here; after a download, this device's speed. */
    private fun refreshMethod() { pane?.let { it.manifest = manifest; it.show(); if (!Downloads.busy) it.measure() } }

    /** The installed pairs: a box (the card uses it), its size, ✕; an update line when the release has newer files. */
    fun refreshPacks() {
        refreshMethod(); refreshStudy()
        if (!Downloads.busy) Downloads.result?.let { a.toast(it); Downloads.result = null }
        packList.removeAllViews()
        val packs = prefs.packs; val installed = packs.installed()
        val pairs = packs.installedPairs().sortedWith(compareBy({ it.second != prefs.answerCode }, { a.langName(it.first) }, { a.langName(it.second) }))
        val ticked = prefs.pairs ?: pairs.map { "${it.first}-${it.second}" }.toSet()
        if (pairs.isEmpty()) packList.addView(Rows.note(a, a.getString(R.string.packs_none)))
        pairs.forEach { pair ->
            val parts = Packs.needed(manifest, listOf(pair))
            val mb = (parts.filter { it.id in installed }.sumOf { it.size } / 1_000_000).toInt()
            val name = Ink.pair(a, pair.first, pair.second)
            val newer = parts.any { installed[it.id].let { s -> s != null && s != it.sha256 } }
            val about = if (manifest.isEmpty()) "" else listOfNotNull(PacksActivity.quality(a, manifest, pair),
                a.getString(if (newer) R.string.pack_size_update else R.string.pack_size, mb)).joinToString(" · ")
            packList.addView(Rows.check(a, name, about, "${pair.first}-${pair.second}" in ticked, remove = {
                Rows.confirm(a, a.getString(R.string.pack_delete_q, name)) { removePair(pair) }
            }) { on -> prefs.pairs = (prefs.pairs ?: ticked).let { if (on) it + "${pair.first}-${pair.second}" else it - "${pair.first}-${pair.second}" }; a.refreshStatus() })
        }
        val updates = Packs.updates(manifest, installed) + if (manifest.isEmpty()) emptyList() else installed.keys.filter { id -> manifest.none { it.id == id } }.map { Packs.stale(it) }
        if (updates.isNotEmpty() && !Downloads.busy)
            packList.addView(Rows.buttons(a, a.getString(R.string.packs_update, (updates.sumOf { it.size } / 1_000_000).coerceAtLeast(1)) to {
                // A part gone from the release (old grammar packs) is removed; the others are downloaded again.
                Downloads.packs(a, updates.filter { c -> manifest.any { it.id == c.id } }, updates.filter { c -> manifest.none { it.id == c.id } }, a.getString(R.string.pack_done, a.getString(R.string.packs_title)))
            }))
        if (Downloads.busy) packList.addView(Rows.note(a, Downloads.status.ifEmpty { "…" }))
        manifestError?.let { e ->
            packList.addView(Rows.note(a, e))
            packList.addView(Rows.buttons(a, a.getString(R.string.lang_retry) to { loadManifest() }))
        }
    }

    private fun removePair(pair: Pair<String, String>) {
        // One download at a time: the running one is shown, the pair stays as it is.
        if (Downloads.busy) { a.showDownload(); return }
        val packs = prefs.packs; val all = packs.installedPairs()
        // Without the list (offline, first start) only the pair's dictionary is known to be its own.
        val freed = if (manifest.isEmpty()) listOf(Packs.stale("dict-${pair.first}-${pair.second}")) else Packs.freed(manifest, all, pair, prefs.mtMethod)
        prefs.pairs = prefs.pairs?.minus("${pair.first}-${pair.second}")
        Downloads.packs(a, emptyList(), freed, a.getString(R.string.pack_removed, Ink.pair(a, pair.first, pair.second)))
    }

    // --- Other dictionaries ---
    private fun buildOther(t: LinearLayout) {
        folderBox = Ink.vertical(a)
        t.addView(folderBox)
        t.addView(Rows.heading(a, a.getString(R.string.own_title)))
        ownList = Ink.vertical(a)
        t.addView(ownList)
        t.addView(Rows.heading(a, a.getString(R.string.get_title)))
        // Each source can be switched off: its dictionaries are not listed for download.
        Catalog.SOURCES.forEach { src ->
            t.addView(Rows.check(a, src.title, a.getString(sourceAbout(src.id)), src.id !in prefs.sourcesOff) {
                prefs.sourcesOff = if (it) prefs.sourcesOff - src.id else prefs.sourcesOff + src.id })
        }
        t.addView(Rows.buttons(a, a.getString(R.string.get_dicts) to {
            if (Catalog.SOURCES.all { it.id in prefs.sourcesOff }) a.toast(a.getString(R.string.no_sources))
            else a.startActivity(Intent(a, CatalogActivity::class.java))
        }))
    }

    fun refreshOther(lib: Library, found: List<StarDict>, folderReadable: Boolean) {
        val own = found.filterNot(lib::isPack)
        val folder = Prefs.defaultDictionaryFolder()
        val permitted = Environment.isExternalStorageManager()
        val roots = prefs.dictionaryRoots
        ownList.removeAllViews()
        if (own.isEmpty()) ownList.addView(Rows.note(a, a.getString(R.string.own_none)))
        own.forEach { d ->
            val root = roots.firstOrNull { d.ifo.toPath().startsWith(it.canonicalFile.toPath()) }
            val where = if (root == prefs.privateDictsDir) a.getString(R.string.dict_private) else root?.let(a::short).orEmpty()
            val state = lib.status[d.id]?.let { if (it == "indexing") a.getString(R.string.st_indexing) else it }
            val words = d.props["wordcount"]?.toIntOrNull()?.let { a.getString(R.string.own_words, "%,d".format(it)) }
            val remove = root?.let { dir ->
                { Rows.confirm(a, a.getString(R.string.dict_delete_q, d.name, where)) { Importer.delete(d.ifo, dir); a.refreshDicts() } }
            }
            ownList.addView(Rows.check(a, d.name, listOfNotNull(words, state, where).joinToString(" · "), d.id !in prefs.dictsOff, remove = remove) {
                prefs.dictsOff = if (it) prefs.dictsOff - d.id else prefs.dictsOff + d.id
                a.refreshDicts()
            })
        }

        val status = when {
            !permitted -> R.string.dict_access_needed
            !folderReadable -> R.string.dict_folder_unavailable
            own.none { it.ifo.toPath().startsWith(folder.canonicalFile.toPath()) } -> R.string.dict_folder_empty
            else -> R.string.dict_folder_ready
        }
        folderBox.removeAllViews()
        folderBox.addView(Rows.panel(a, a.getString(R.string.folder_title), folder.path, a.getString(status)))
        folderBox.addView(Rows.buttons(a, a.getString(R.string.import_file) to { pickFiles() }))
        folderBox.addView(Rows.note(a, a.getString(R.string.import_d)))
    }

    private fun sourceAbout(id: String) = when (id) { "wikdict" -> R.string.cat_wikdict; "wiktionary" -> R.string.cat_wiktionary; else -> R.string.cat_freedict }

    private fun pickFiles() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        runCatching { a.startActivityForResult(intent, FILES) }
            .onFailure { a.toast(a.getString(R.string.import_failed, it.localizedMessage.orEmpty())) }
    }

    fun onResult(requestCode: Int, data: Intent) {
        if (requestCode != FILES) return
        val uris = data.clipData?.let { clip -> (0 until clip.itemCount).map { clip.getItemAt(it).uri } }
            ?: listOfNotNull(data.data)
        if (uris.isEmpty()) return
        a.toast(a.getString(R.string.importing))
        a.launch {
            val target = prefs.dictsDir
            val result = withContext(Dispatchers.IO) {
                runCatching { DocumentImport(a.contentResolver, a.cacheDir, target).files(uris, ::displayName) }
            }
            result.fold({ (added, already) ->
                val message = when {
                    added.isNotEmpty() -> a.getString(R.string.imported, added.size)
                    already.isNotEmpty() -> a.getString(R.string.already_there, already.joinToString())
                    else -> a.getString(R.string.dict_import_incomplete)
                }
                a.toast(message)
            }, { a.toast(a.getString(R.string.import_failed, it.localizedMessage.orEmpty())) })
            a.refreshDicts()
        }
    }

    private fun displayName(uri: Uri) = Ink.displayName(a, uri) ?: uri.lastPathSegment.orEmpty()

    companion object {
        const val FILES = 1
    }
}
