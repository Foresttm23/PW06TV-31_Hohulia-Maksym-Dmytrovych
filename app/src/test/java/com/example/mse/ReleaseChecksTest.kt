package com.example.mse

import com.example.mse.logic.BuildFacts
import com.example.mse.logic.CheckStatus
import com.example.mse.logic.ReleaseInfo
import com.example.mse.logic.SmokeCheck
import com.example.mse.logic.SmokeRunner
import com.example.mse.ui.screens.task27.ReleaseViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ReleaseChecksTest {
    @After fun tearDown() = Dispatchers.resetMain()

    private val releaseFacts = BuildFacts("1.6.0", 6, "prod", "release", debuggable = false, minified = true,
        certSubject = "CN=Hohulia Maksym,OU=TV-31,O=KPI Igor Sikorsky,L=Kyiv,C=UA", certSha256 = "AA")

    @Test
    fun `самоперевірка ізолює збої, тайм-аути й помилки R8, рахує час і не ковтає скасування`() = runTest {
        val runner = SmokeRunner(clock = { testScheduler.currentTime }, timeoutMs = 2_000)
        val snapshots = mutableListOf<List<CheckStatus>>()
        val results = runner.run(
            listOf(
                SmokeCheck("ok", "Room") { delay(120); "ok" },
                SmokeCheck("boom", "Gson") { error("поля DTO не заповнились") },
                SmokeCheck("slow", "PDF") { delay(10_000); "never" },
                SmokeCheck("r8", "Retrofit") { throw NoSuchMethodError("LevelsDto.<init>") },
                SmokeCheck("last", "DataStore") { "тема" }
            )
        ) { snapshots += it.map { r -> r.status } }

        assertEquals(listOf(CheckStatus.PASSED, CheckStatus.FAILED, CheckStatus.FAILED, CheckStatus.FAILED, CheckStatus.PASSED), results.map { it.status })
        assertEquals(120L, results[0].durationMs)
        assertEquals("IllegalStateException: поля DTO не заповнились", results[1].details)
        assertEquals("Тайм-аут 2 с", results[2].details)
        assertEquals(2_000L, results[2].durationMs)
        assertTrue(results[3].details.startsWith("NoSuchMethodError"))   // наслідок агресивного R8 не валить застосунок
        assertEquals(List(5) { CheckStatus.PENDING }, snapshots.first())
        assertEquals(CheckStatus.RUNNING, snapshots[1][0])                // кожна перевірка видима як «виконується»
        assertEquals(1 + 5 * 2, snapshots.size)

        // Скасування ззовні (користувач пішов з екрана) не перетворюється на «помилку перевірки».
        val job = async { runner.run(listOf(SmokeCheck("hang", "Hang") { awaitCancellation() })) {} }
        runCurrent()
        job.cancel()
        assertTrue(runCatching { job.await() }.exceptionOrNull() is CancellationException)
    }

    @Test
    fun `чек-лист відрізняє release-збірку від debug, відбиток сертифіката коректний, а повторний запуск не дублюється`() = runTest {
        // Тестовий вектор SHA-256 з FIPS 180-2 для рядка "abc".
        assertEquals(
            "BA:78:16:BF:8F:01:CF:EA:41:41:40:DE:5D:AE:22:23:B0:03:61:A3:96:17:7A:9C:B4:10:FF:61:F2:00:15:AD",
            ReleaseInfo.sha256("abc".toByteArray())
        )
        assertTrue(ReleaseInfo.isDebugCertificate("C=US,O=Android,CN=Android Debug"))
        assertFalse(ReleaseInfo.isDebugCertificate(releaseFacts.certSubject))

        assertTrue(ReleaseInfo.checklist(releaseFacts).all { it.ok })
        val debug = releaseFacts.copy(flavor = "demo", buildType = "debug", debuggable = true, minified = false, certSubject = "C=US,O=Android,CN=Android Debug", versionCode = 1)
        val failed = ReleaseInfo.checklist(debug).filterNot { it.ok }.map { it.title }
        assertEquals(6, failed.size)
        assertTrue("Підпис release-ключем" in failed)

        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        var built = 0
        val vm = ReleaseViewModel(releaseFacts, listOf("Android" to "17"), {
            built++
            listOf(SmokeCheck("a", "A") { delay(50); "ok" }, SmokeCheck("b", "B") { error("x") })
        })
        assertEquals(6, vm.uiState.value.checklist.count { it.ok })
        vm.runChecks()
        vm.runChecks()                                                    // натискання під час виконання ігнорується
        runCurrent()
        assertTrue(vm.uiState.value.running)
        advanceUntilIdle()
        assertEquals(1, built)
        assertFalse(vm.uiState.value.running)
        assertEquals(1 to 1, vm.uiState.value.passed to vm.uiState.value.failed)
        assertEquals(1, vm.uiState.value.runs)
    }
}
