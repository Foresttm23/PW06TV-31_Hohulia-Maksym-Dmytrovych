package com.example.mse.data.source

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.pdf.PdfRenderer
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Build
import android.os.ParcelFileDescriptor
import com.example.mse.BuildConfig
import com.example.mse.data.db.HydroDatabase
import com.example.mse.data.remote.RemoteLevelSource
import com.example.mse.data.remote.mock.MockLevelsServer
import com.example.mse.data.repository.AssetStationCatalogSource
import com.example.mse.data.repository.EnergyFileRepository
import com.example.mse.data.repository.LoadResult
import com.example.mse.logic.BuildFacts
import com.example.mse.logic.EnergyDemoData
import com.example.mse.logic.ReleaseInfo
import com.example.mse.logic.ReportBuilder
import com.example.mse.logic.SmokeCheck
import com.example.mse.model.FileFormat
import com.example.mse.model.MediaKind
import com.example.mse.model.ReportRequest
import com.example.mse.model.ReportSection
import com.example.mse.ui.components.decodeSampled
import com.example.mse.ui.components.imageSize
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

object AppSmokeChecks {
    fun buildFacts(context: Context): BuildFacts {
        val pm = context.packageManager
        val cert = runCatching {
            val bytes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures?.firstOrNull()?.toByteArray()
            }
            bytes?.let { b ->
                val x509 = CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(b)) as X509Certificate
                x509.subjectX500Principal.name to ReleaseInfo.sha256(b)
            }
        }.getOrNull()
        return BuildFacts(
            versionName = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE.toLong(),
            flavor = BuildConfig.FLAVOR,
            buildType = BuildConfig.BUILD_TYPE,
            debuggable = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0,
            minified = BuildConfig.MINIFIED,
            certSubject = cert?.first,
            certSha256 = cert?.second
        )
    }

    // Кожна перевірка проходить реальним шляхом коду застосунку (Room, Gson, Retrofit, PdfDocument, BitmapFactory),
    // тож у release-збірці вона ловить класи й поля, які R8 помилково видалив чи перейменував.
    fun checks(context: Context): List<SmokeCheck> {
        val tmp = File(context.cacheDir, "smoke").apply { deleteRecursively(); mkdirs() }
        return listOf(
            SmokeCheck("room", "Room: локальна база (Task 8–9)") {
                val n = HydroDatabase.getInstance(context).hydroRecordDao().getAllRecords().first().size
                "таблиця hydro_records доступна, записів: $n"
            },
            SmokeCheck("gson", "Gson після R8: каталог станцій") {
                val catalog = AssetStationCatalogSource(context, Gson()).load()
                val stations = catalog.stations.orEmpty()
                check(stations.isNotEmpty() && stations.all { it.name != null }) { "поля DTO не заповнились — перевірте keep-правила" }
                "${stations.size} станцій, перша: ${stations.first().name}"
            },
            SmokeCheck("files", "CSV/JSON: запис і читання (Task 22)") {
                val repo = EnergyFileRepository(InternalFileStore(File(tmp, "energy")))
                val data = EnergyDemoData.generate(3, System.currentTimeMillis())
                val sizes = mutableListOf<String>()
                for (f in FileFormat.entries) {
                    repo.save(f, data).getOrThrow()
                    val loaded = repo.load(f) as LoadResult.Loaded
                    check(loaded.report.records == data) { "${f.title}: дані після читання відрізняються" }
                    sizes += "${f.title} ${loaded.bytes} Б"
                }
                sizes.joinToString()
            },
            SmokeCheck("retrofit", "Retrofit + mocked SCADA (Task 25)") {
                val dto = RemoteLevelSource.create(MockLevelsServer(latencyMs = 50)).current("GA-3")
                check(dto.upstreamM > 0) { "порожня відповідь" }
                "ВБ ${"%.2f".format(dto.upstreamM)} м, Q ${dto.flowM3s.toInt()} м³/с"
            },
            SmokeCheck("pdf", "PDF: генерація й рендер (Task 24)") {
                val writer = AndroidPdfReportWriter()
                val now = System.currentTimeMillis()
                val plan = ReportBuilder.build(
                    ReportRequest(author = "Самоперевірка", periodDays = 7, sections = setOf(ReportSection.SUMMARY, ReportSection.GENERATION_CHART)),
                    EnergyDemoData.generate(10, now), now, writer::measure
                )
                val file = File(tmp, "smoke.pdf")
                writer.write(plan, file, now) { _, _ -> }
                val pages = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { PdfRenderer(it).use { r -> r.pageCount } }
                check(pages == plan.totalPages) { "сторінок $pages замість ${plan.totalPages}" }
                "$pages стор., ${file.length() / 1024} КБ"
            },
            SmokeCheck("media", "Медіа: сигнатура, індекс, мініатюра (Task 23)") {
                val vault = FileMediaVault(File(tmp, "media"), ::imageSize)
                val (name, file) = withContext(Dispatchers.IO) { DemoMediaFactory.create(context, "Самоперевірка") }.first()
                val item = vault.import("smoke", name) { file.inputStream() }
                check(item.kind == MediaKind.PHOTO_JPEG) { "тип ${item.kind}" }
                val thumb = withContext(Dispatchers.IO) { decodeSampled(vault.fileOf(item), 160, 160) } ?: error("мініатюра не декодувалась")
                "${item.width}×${item.height} → мініатюра ${thumb.width}×${thumb.height}"
            },
            SmokeCheck("datastore", "DataStore: налаштування теми (Task 26)") {
                val p = DataStoreThemeStore.get(context).prefs.first()
                "тема ${p.mode.title}, dynamic=${p.dynamicColor}"
            },
            SmokeCheck("sensors", "Датчики пристрою (Task 21)") {
                val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
                val names = listOf(Sensor.TYPE_ACCELEROMETER to "акселерометр", Sensor.TYPE_GYROSCOPE to "гіроскоп", Sensor.TYPE_MAGNETIC_FIELD to "магнітометр")
                    .filter { sm.getDefaultSensor(it.first) != null }.map { it.second }
                check(names.isNotEmpty()) { "немає жодного датчика руху" }
                names.joinToString()
            }
        )
    }
}
