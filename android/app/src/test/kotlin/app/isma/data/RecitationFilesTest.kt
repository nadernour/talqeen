package app.isma.data

import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class RecitationFilesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val files by lazy { RecitationFiles(folder.root) }

    @Test
    fun unpackedSurahHasItsPhrases() {
        writeArchive(
            files.archive(minshawi, 37),
            "phrases.txt" to "151 152 1 1 0 9000\n153 153 1 2 11020 4000\n154 154 1 1 16000 600\n",
            "sound.opus" to "his voice",
        )

        files.unpack(minshawi, 37)

        assertEquals(setOf(37), files.downloadedSurahs(minshawi))
        val (joined, next, last) = files.phrases(minshawi, 37)
        assertEquals(151..152, joined.verses)
        assertEquals(9_000, joined.recitedMs)
        assertEquals(0, joined.startMs)
        assertEquals(11_020, joined.heardMs)
        assertEquals("his voice", joined.sound.readText())
        assertEquals(11_020, next.startMs)
        assertEquals(1, next.number)
        assertEquals(2, next.phrasesInVerse)
        assertEquals(next, files.phrase(next.id))
        assertEquals(1_200, last.heardMs) // It never lasts longer than the user's turn would
    }

    @Test
    fun deletedSurahLeavesNothingBehind() {
        writeArchive(files.archive(minshawi, 1), "phrases.txt" to "1 1 1 1 0 600\n", "sound.opus" to "sound")
        files.unpack(minshawi, 1)
        val (deleted) = files.phrases(minshawi, 1)

        files.delete(minshawi, 1)

        assertNull(files.phrase(deleted.id))

        assertEquals(emptySet(), files.downloadedSurahs(minshawi))
        assertEquals(emptyList(), folder.root.resolve(minshawi).list().orEmpty().toList())
    }

    @Test
    fun recitersAreKeptApart() {
        for ((reciter, sound) in listOf(minshawi to "his voice", "husary" to "another voice")) {
            writeArchive(
                files.archive(reciter, 1),
                "phrases.txt" to "1 1 1 1 0 600\n",
                "sound.opus" to sound,
            )
            files.unpack(reciter, 1)
        }

        assertEquals("his voice", files.phrases(minshawi, 1).single().sound.readText())
        val (other) = files.phrases("husary", 1)
        assertEquals("another voice", other.sound.readText())
        assertEquals(other, files.phrase(other.id))
    }

    @Test
    fun damagedArchiveIsDeleted() {
        val archive = files.archive(minshawi, 2)
        writeArchive(archive, "sound.opus" to "sound ".repeat(1_000))
        val bytes = archive.readBytes()
        bytes[bytes.size / 3] = (bytes[bytes.size / 3] + 1).toByte()
        archive.writeBytes(bytes)

        assertFailsWith<IOException> { files.unpack(minshawi, 2) }

        assertFalse(archive.exists())
        assertEquals(emptySet(), files.downloadedSurahs(minshawi))
    }

    @Test
    fun surahWithoutItsSoundIsNotKept() {
        writeArchive(files.archive(minshawi, 2), "phrases.txt" to "1 1 1 1 0 600\n")

        assertFailsWith<IOException> { files.unpack(minshawi, 2) }

        assertEquals(emptySet(), files.downloadedSurahs(minshawi))
    }

    @Test
    fun downloadOfVersion1IsReplaced() {
        val old = folder.newFolder(minshawi, "1")
        old.resolve("phrases.txt").writeText("1 1 1 1 600\n")
        old.resolve("0.opus").writeText("a phrase")
        assertEquals(emptySet(), files.downloadedSurahs(minshawi))
        assertNull(files.phrase("$minshawi/1/0"))

        writeArchive(files.archive(minshawi, 1), "phrases.txt" to "1 1 1 1 0 600\n", "sound.opus" to "sound")
        files.unpack(minshawi, 1)

        assertEquals(setOf(1), files.downloadedSurahs(minshawi))
        assertEquals(setOf("phrases.txt", "sound.opus"), old.list().orEmpty().toSet())
    }

    @Test
    fun fileThatIsNotAnArchiveIsNotKept() {
        files.archive(minshawi, 2).writeBytes(ByteArray(10_000))

        assertFailsWith<IOException> { files.unpack(minshawi, 2) }

        assertEquals(emptySet(), files.downloadedSurahs(minshawi))
    }

    @Test
    fun surahIsNotDownloadedBeforeItIsUnpacked() {
        files.archive(minshawi, 2).writeText("the first part of the download")
        folder.newFolder(minshawi, "3.unpacked")

        assertEquals(emptySet(), files.downloadedSurahs(minshawi))
    }

    @Test
    fun idOfASurahIsNotAPhrase() {
        assertNull(files.phrase("2"))
        assertNull(files.phrase(""))
    }

    private fun writeArchive(archive: File, vararg entries: Pair<String, String>) {
        ZipOutputStream(archive.outputStream()).use { zip ->
            entries.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray())
            }
        }
    }
}
