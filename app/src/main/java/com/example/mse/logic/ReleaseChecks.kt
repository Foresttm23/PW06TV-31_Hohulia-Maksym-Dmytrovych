package com.example.mse.logic

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import java.security.MessageDigest

enum class CheckStatus(val title: String) { PENDING("Очікує"), RUNNING("Виконується"), PASSED("OK"), FAILED("Помилка") }

data class SmokeCheck(val id: String, val title: String, val run: suspend () -> String)

data class CheckResult(val id: String, val title: String, val status: CheckStatus, val details: String = "", val durationMs: Long = 0)

// Самоперевірка ключових функцій збірки: кожна перевірка ізольована (виняток або тайм-аут однієї не зупиняє
// решту), а результат містить час виконання — так видно, чи не зламала R8-оптимізація рефлексію Gson/Room.
class SmokeRunner(private val clock: () -> Long = System::currentTimeMillis, private val timeoutMs: Long = 10_000) {
    suspend fun run(checks: List<SmokeCheck>, onUpdate: (List<CheckResult>) -> Unit): List<CheckResult> {
        val results = checks.map { CheckResult(it.id, it.title, CheckStatus.PENDING) }.toMutableList()
        onUpdate(results.toList())
        checks.forEachIndexed { i, check ->
            results[i] = results[i].copy(status = CheckStatus.RUNNING)
            onUpdate(results.toList())
            val start = clock()
            results[i] = try {
                val details = withTimeout(timeoutMs) { check.run() }
                results[i].copy(status = CheckStatus.PASSED, details = details, durationMs = clock() - start)
            } catch (e: TimeoutCancellationException) {
                results[i].copy(status = CheckStatus.FAILED, details = "Тайм-аут ${timeoutMs / 1000} с", durationMs = clock() - start)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                results[i].copy(status = CheckStatus.FAILED, details = "${e.javaClass.simpleName}: ${e.message}", durationMs = clock() - start)
            } catch (e: LinkageError) {
                // NoSuchMethodError/NoClassDefFoundError — типовий наслідок занадто агресивного R8.
                results[i].copy(status = CheckStatus.FAILED, details = "${e.javaClass.simpleName}: ${e.message}", durationMs = clock() - start)
            }
            onUpdate(results.toList())
        }
        return results
    }
}

data class BuildFacts(
    val versionName: String,
    val versionCode: Long,
    val flavor: String,
    val buildType: String,
    val debuggable: Boolean,
    val minified: Boolean,
    val certSubject: String?,
    val certSha256: String?
)

data class ChecklistItem(val title: String, val ok: Boolean, val hint: String)

object ReleaseInfo {
    fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(":") { "%02X".format(it) }

    // Debug-збірки Android Studio підписує автоматично згенерованим сертифікатом «CN=Android Debug».
    fun isDebugCertificate(subject: String?): Boolean = subject?.contains("CN=Android Debug", ignoreCase = true) == true

    fun checklist(f: BuildFacts): List<ChecklistItem> = listOf(
        ChecklistItem("Тип збірки release", f.buildType == "release", "./gradlew assembleProdRelease"),
        ChecklistItem("Не debuggable", !f.debuggable, "android:debuggable=false у release"),
        ChecklistItem("R8: мініфікація та обфускація", f.minified, "isMinifyEnabled = true, isShrinkResources = true"),
        ChecklistItem("Підпис release-ключем", f.certSubject != null && !isDebugCertificate(f.certSubject), "signingConfigs.release з keystore.properties"),
        ChecklistItem("versionCode > 1", f.versionCode > 1, "збільшувати при кожній публікації"),
        ChecklistItem("Канал збірки prod", f.flavor == "prod", "demo — лише для внутрішнього тестування")
    )
}
