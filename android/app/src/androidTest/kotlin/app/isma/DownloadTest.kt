package app.isma

import androidx.work.ListenableWorker.Result
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import app.isma.data.DownloadState
import app.isma.data.SurahDownloadWorker
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Rule

class DownloadTest {
    @get:Rule
    val freshApp = FreshAppRule()

    private val server = testApp.server
    private val recitation = testApp.container.recitationRepository
    private val files = testApp.container.recitationFiles

    @Test
    fun downloadedSurahIsReadyToPractise() = runBlocking {
        assertNotEquals(DownloadState.Ready, recitation.downloads(testReciter.id).first()[TEST_SURAH])

        downloadTestSurah()

        assertEquals("/${testReciter.release}/$TEST_SURAH.zip", server.requestedPaths.last())
        val phrases = recitation.phrases(testReciter.id, TEST_SURAH)
        assertEquals(listOf(0..0, 1..1, 2..2, 2..2, 3..3), phrases.map { it.verses })
        assertEquals(phrases, phrases.filter { it.sound.length() > 0 })
    }

    @Test
    fun interruptedDownloadContinuesWithTheMissingPart() = runBlocking {
        server.troubles += Trouble.CONNECTION_LOST_HALFWAY

        assertEquals(Result.retry(), download())
        val received = files.archive(testReciter.id, TEST_SURAH).length().toInt()
        assertEquals(Result.success(), download(retries = 1))

        assertContentEquals(listOf(0, received), server.requestedStarts)
        assertEquals(DownloadState.Ready, recitation.downloads(testReciter.id).first()[TEST_SURAH])
    }

    @Test
    fun downloadThatOnlyHasToBeUnpackedIsNotRepeated() = runBlocking {
        files.archive(testReciter.id, TEST_SURAH).writeBytes(server.archive)

        assertEquals(Result.success(), download())

        assertEquals(DownloadState.Ready, recitation.downloads(testReciter.id).first()[TEST_SURAH])
    }

    @Test
    fun serverThatCannotContinueStartsAgain() = runBlocking {
        files.archive(testReciter.id, TEST_SURAH).writeText("an old part")
        server.troubles += Trouble.RANGES_NOT_SUPPORTED

        assertEquals(Result.success(), download())

        assertEquals(DownloadState.Ready, recitation.downloads(testReciter.id).first()[TEST_SURAH])
    }

    @Test
    fun damagedDownloadStartsAgain() = runBlocking {
        files.archive(testReciter.id, TEST_SURAH).writeBytes(ByteArray(server.archive.size))

        assertEquals(Result.retry(), download())
        assertEquals(Result.success(), download(retries = 1))

        assertContentEquals(listOf(server.archive.size, 0), server.requestedStarts)
    }

    @Test
    fun downloadFailsWhenNothingArrivesForLong() = runBlocking {
        server.troubles += listOf(Trouble.SERVER_ERROR, Trouble.SERVER_ERROR)

        assertEquals(Result.retry(), download(retries = 3))
        assertEquals(Result.failure(), download(retries = 4))
    }

    @Test
    fun badConnectionIsTriedAgainAsLongAsSomethingArrives() = runBlocking {
        server.troubles += Trouble.CONNECTION_LOST_HALFWAY

        assertEquals(Result.retry(), download(retries = 50))
        assertEquals(Result.success(), download(retries = 51))
    }

    @Test
    fun fullPhoneIsNotTriedAgain() = runBlocking {
        server.troubles += Trouble.LARGER_THAN_THE_PHONE

        val storageFull = workDataOf(SurahDownloadWorker.STORAGE_FULL_KEY to true)
        assertEquals(Result.failure(storageFull), download())
        assertEquals(0, files.archive(testReciter.id, TEST_SURAH).length())
    }

    @Test
    fun downloadOfAllBringsOnlyTheMissingSurahs() = runBlocking {
        downloadTestSurah()
        server.requestedPaths.clear()

        assertEquals(Result.success(), download(surah = SurahDownloadWorker.ALL_SURAHS))

        val missing = (1..114) - TEST_SURAH
        val paths = missing.map { "/${testReciter.release}/${it.toString().padStart(3, '0')}.zip" }
        assertEquals(paths, server.requestedPaths.toList())
        assertEquals((1..114).toSet(), files.downloadedSurahs(testReciter.id))
    }

    @Test
    fun interruptedDownloadOfAllContinues() = runBlocking {
        server.troubles += Trouble.RANGES_NOT_SUPPORTED // The first surah arrives
        server.troubles += Trouble.SERVER_ERROR

        val all = SurahDownloadWorker.ALL_SURAHS
        assertEquals(Result.retry(), download(retries = 50, surah = all))
        assertEquals(setOf(1), files.downloadedSurahs(testReciter.id))
        assertEquals(Result.success(), download(retries = 51, surah = all))
        assertEquals(114, files.downloadedSurahs(testReciter.id).size)
    }

    @Test
    fun downloadOfAllNeverGivesUpWithoutInternet() = runBlocking {
        val all = SurahDownloadWorker.ALL_SURAHS
        server.troubles += List(3) { Trouble.SERVER_ERROR } // Nothing arrives, many times

        for (retries in listOf(4, 50, 1000)) assertEquals(Result.retry(), download(retries, all))
        assertEquals(Result.success(), download(retries = 1001, surah = all))
    }

    @Test
    fun missingFileIsNotTriedAgain() = runBlocking {
        server.troubles += Trouble.MISSING_FILE

        assertEquals(Result.failure(), download(surah = SurahDownloadWorker.ALL_SURAHS))
    }

    @Test
    fun surahIsNotDownloadedTwiceAtTheSameTime() = runBlocking {
        val results = List(2) { async(Dispatchers.IO) { download() } }.awaitAll()

        assertEquals(listOf(Result.success(), Result.success()), results)
        assertEquals(1, server.requestedStarts.size)
    }

    @Test
    fun downloadOfAllIsCancelled() = runBlocking {
        recitation.downloadAll(testReciter.id)
        withTimeout(20_000) {
            recitation.downloadOfAll(testReciter.id).first { it.state is DownloadState.Downloading }
            recitation.cancelDownloadOfAll(testReciter.id)
            recitation.downloadOfAll(testReciter.id).first { it.state == DownloadState.Missing }
        }
        assertTrue(files.downloadedSurahs(testReciter.id).size < 114)
    }

    private suspend fun download(retries: Int = 0, surah: Int = TEST_SURAH): Result =
        TestListenableWorkerBuilder<SurahDownloadWorker>(
            testApp,
            SurahDownloadWorker.input(testReciter.id, surah),
            runAttemptCount = retries,
        ).build().doWork()
}
