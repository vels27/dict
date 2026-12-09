package io.github.kafeg.inkpeek.stardict

import android.content.ContentResolver
import android.net.Uri
import java.io.File
import java.io.IOException
import java.nio.file.Files

/** Imports through the Android document grant. StarDict can then mmap the local index and seek in the dictionary. */
class DocumentImport(private val resolver: ContentResolver, private val cache: File, private val target: File) {
    private data class Entry(val uri: Uri, val name: String)
    private val added = mutableListOf<File>()
    private val already = mutableListOf<String>()

    fun files(uris: List<Uri>, nameOf: (Uri) -> String): Imported {
        importEntries(uris.map { Entry(it, nameOf(it)) })
        return Imported(added, already)
    }

    private fun importEntries(entries: List<Entry>) {
        val loose = entries.mapNotNull { entry -> Importer.dictFileName(entry.name)?.let { it to entry } }.toMap()
        val names = loose.keys
        val bases = names.filter { it.endsWith(".ifo") }.map { it.removeSuffix(".ifo") }
        val complete = bases.filter { Importer.hasRequiredFiles(it, names) }
        if (complete.isNotEmpty()) {
            val staged = Files.createTempDirectory(cache.toPath(), "stardict-").toFile()
            try {
                complete.forEach { base ->
                    StarDict.EXT.forEach { extension ->
                        val name = base + extension
                        loose[name]?.let { entry -> read(entry) { input ->
                            File(staged, name).outputStream().use { input.copyTo(it) }
                        } }
                    }
                }
                record(Importer.collect(staged, target))
            } finally {
                staged.deleteRecursively()
            }
        }
        entries.filter { Importer.isArchive(it.name) }.forEach { entry ->
            read(entry) { record(Importer.importStream(entry.name, it, target, cache)) }
        }
    }

    private fun <T> read(entry: Entry, use: (java.io.InputStream) -> T): T =
        (resolver.openInputStream(entry.uri) ?: throw IOException(entry.name)).use(use)

    private fun record(result: Imported) {
        added += result.added
        already += result.already
    }
}
