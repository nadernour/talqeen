package app.isma.data

import android.annotation.SuppressLint
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipInputStream

private const val PHRASES_FILE = "phrases.txt"
private const val SOUND_FILE = "sound.opus"

/** How long his voice may fade away after the last phrase of a surah. */
private const val LAST_PAUSE_MS = 1_000L

/**
 * The downloaded surahs. Every reciter has a folder, and in it one for each surah, named after its
 * number.
 *
 * The folder of a surah has one sound file with the whole recitation, and a text file that tells line by
 * line where the phrases are in it.
 */
class RecitationFiles(private val folder: File) {
    private val phrases = ConcurrentHashMap<Pair<String, Int>, List<Phrase>>()

    fun downloadedSurahs(reciter: String): Set<Int> =
        folder.resolve(reciter).list().orEmpty().mapNotNull(String::toIntOrNull)
            .filter { folder.resolve("$reciter/$it/$SOUND_FILE").exists() }
            .toSet()

    /** Returns the phrases of a downloaded surah in the order of the recitation. */
    fun phrases(reciter: String, surah: Int): List<Phrase> = phrases.getOrPut(reciter to surah) {
        readPhrases(reciter, surah, folder.resolve("$reciter/$surah"))
    }

    /** Returns the phrase with this [Phrase.id], or null if it doesn't exist or was deleted. */
    fun phrase(id: String): Phrase? {
        val (reciter, surah, index) = id.split("/").takeIf { it.size == 3 } ?: return null
        return try {
            phrases(reciter, surah.toInt()).getOrNull(index.toInt())
        } catch (_: IOException) {
            null // The player can still name a phrase of a surah that was just deleted
        }
    }

    /** The file to download a surah into. It stays there until the surah is complete. */
    fun archive(reciter: String, surah: Int): File =
        folder.resolve(reciter).also(File::mkdirs).resolve("$surah.zip")

    /** How many bytes there is still room for. Android clears caches by itself when it gets low. */
    @get:SuppressLint("UsableSpace")
    val freeSpace: Long get() = folder.also(File::mkdirs).usableSpace // 0 without the folder

    /**
     * Unpacks a downloaded archive and deletes it, even if it turns out to be damaged.
     *
     * The folder gets its name only at the end, so a surah is either complete or not there.
     */
    @Throws(IOException::class)
    fun unpack(reciter: String, surah: Int) {
        val archive = archive(reciter, surah)
        val unpacked = folder.resolve("$reciter/$surah.unpacked")
        unpacked.deleteRecursively()
        unpacked.mkdirs()
        try {
            ZipInputStream(archive.inputStream().buffered()).use { zip ->
                generateSequence(zip::getNextEntry).forEach { entry ->
                    unpacked.resolve(File(entry.name).name).outputStream().use(zip::copyTo)
                }
            }
        } finally {
            archive.delete()
        }
        val isComplete =
            readPhrases(reciter, surah, unpacked).isNotEmpty() && unpacked.resolve(SOUND_FILE).exists()
        val surahFolder = folder.resolve("$reciter/$surah")
        surahFolder.deleteRecursively() // Version 1.0 had a file for every phrase there
        if (!isComplete || !unpacked.renameTo(surahFolder)) {
            throw IOException("Can't keep surah $surah")
        }
    }

    /** Deletes what has arrived of one surah, or of all that aren't complete. */
    fun deleteUnfinished(reciter: String, surah: Int? = null) {
        folder.resolve(reciter).listFiles().orEmpty()
            .filter { if (surah == null) it.extension == "zip" else it.name == "$surah.zip" }
            .forEach(File::delete)
    }

    /** The folder loses its name first, so that a surah is never there with only some files. */
    fun delete(reciter: String, surah: Int) {
        val unpacked = folder.resolve("$reciter/$surah.unpacked")
        unpacked.deleteRecursively()
        folder.resolve("$reciter/$surah").renameTo(unpacked)
        phrases -= reciter to surah
        unpacked.deleteRecursively()
    }

    private fun readPhrases(reciter: String, surah: Int, surahFolder: File): List<Phrase> {
        val lines = surahFolder.resolve(PHRASES_FILE).readLines()
            .map { line -> line.split(" ").map(String::toInt) }
        if (lines.any { it.size != 6 }) throw IOException("Can't read the phrases of surah $surah")
        return lines.mapIndexed { index, line ->
            val (firstVerse, lastVerse, number, phrasesInVerse, startMs) = line
            val recitedMs = line.last().toLong()
            val nextStartMs = lines.getOrNull(index + 1)?.get(4)?.toLong()
            Phrase(
                reciter = reciter,
                surah = surah,
                index = index,
                verses = firstVerse..lastVerse,
                number = number,
                phrasesInVerse = phrasesInVerse,
                startMs = startMs.toLong(),
                recitedMs = recitedMs,
                heardMs = nextStartMs?.minus(startMs) ?: (recitedMs + minOf(recitedMs, LAST_PAUSE_MS)),
                sound = surahFolder.resolve(SOUND_FILE),
            )
        }
    }
}
