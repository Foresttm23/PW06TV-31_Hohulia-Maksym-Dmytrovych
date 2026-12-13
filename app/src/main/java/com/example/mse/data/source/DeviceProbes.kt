package com.example.mse.data.source

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.os.BatteryManager
import android.os.Process
import android.os.StatFs
import androidx.core.content.ContextCompat
import com.example.mse.logic.ResourceMath
import com.example.mse.model.BatterySample
import com.example.mse.model.CoreFreq
import com.example.mse.model.MemorySample
import com.example.mse.model.StorageSample
import com.example.mse.model.TrafficSample
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import java.io.File

interface ResourceProbes {
    val cores: Int
    fun cpuTicks(): Long
    fun coreFreqs(): List<CoreFreq>
    fun threads(): Int
    fun memory(): MemorySample
    fun traffic(): TrafficSample
    fun storage(): StorageSample
    fun battery(): Flow<BatterySample>
}

class AndroidResourceProbes(private val context: Context) : ResourceProbes {
    private val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    private val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
    override val cores: Int = Runtime.getRuntime().availableProcessors()

    // Загальносистемний /proc/stat з Android 8 недоступний застосункам — міряємо CPU власного процесу.
    // Якщо /proc/self/stat не читається, Process.getElapsedCpuTime() дає той самий час у мс (= тіки × 10).
    override fun cpuTicks(): Long =
        runCatching { ResourceMath.parseProcStatTicks(File("/proc/self/stat").readText()) }.getOrNull()
            ?: (Process.getElapsedCpuTime() / 10)

    override fun coreFreqs(): List<CoreFreq> {
        val raw = (0 until cores).mapNotNull { i ->
            val dir = "/sys/devices/system/cpu/cpu$i/cpufreq"
            val cur = runCatching { File("$dir/scaling_cur_freq").readText().trim().toLong() }.getOrNull() ?: return@mapNotNull null
            cur to runCatching { File("$dir/cpuinfo_max_freq").readText().trim().toLong() }.getOrNull()
        }
        // Емулятор віддає cpuinfo_max_freq = 2 кГц — такий максимум безглуздий, тоді шкала відносна до найшвидшого ядра.
        val fallback = raw.maxOfOrNull { it.first } ?: 0
        return raw.map { (cur, max) -> CoreFreq(cur, if (max != null && max >= cur) max else fallback) }
    }

    override fun threads(): Int = Thread.activeCount()

    override fun memory(): MemorySample {
        val info = ActivityManager.MemoryInfo().also(am::getMemoryInfo)
        val rt = Runtime.getRuntime()
        return MemorySample(info.totalMem, info.availMem, info.lowMemory, rt.totalMemory() - rt.freeMemory(), rt.maxMemory())
    }

    override fun traffic(): TrafficSample {
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        val type = when {
            caps == null -> "Немає мережі"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Мобільна"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "Інша"
        }
        return TrafficSample(TrafficStats.getTotalRxBytes(), TrafficStats.getTotalTxBytes(), type)
    }

    // Обхід каталогів застосунку — найдорожчий вимір, тому ViewModel викликає його рідко і лише на IO-диспетчері.
    override fun storage(): StorageSample {
        val stat = StatFs(context.filesDir.path)
        val app = listOf(context.filesDir, context.cacheDir).sumOf { d -> d.walkTopDown().filter { it.isFile }.sumOf { it.length() } }
        return StorageSample(stat.totalBytes, stat.availableBytes, app)
    }

    // Стан батареї — sticky broadcast: значення приходить одразу при підписці, далі лише при зміні (без опитування).
    override fun battery(): Flow<BatterySample> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { trySend(parse(i)) }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
            ?.let { trySend(parse(it)) }
        awaitClose { context.unregisterReceiver(receiver) }
    }

    private fun parse(i: Intent): BatterySample {
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        val health = when (i.getIntExtra(BatteryManager.EXTRA_HEALTH, 0)) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "Добрий"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Перегрів"
            BatteryManager.BATTERY_HEALTH_DEAD -> "Зношена"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Перенапруга"
            BatteryManager.BATTERY_HEALTH_COLD -> "Переохолодження"
            else -> "Невідомо"
        }
        // CURRENT_NOW у мкА; на емуляторі й частині пристроїв повертає 0 або Int.MIN_VALUE — тоді не показуємо.
        val current = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW).takeIf { it != 0 && it != Int.MIN_VALUE }?.div(1000)
        return BatterySample(
            levelPercent = level * 100 / scale,
            charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL,
            source = when (plugged) {
                BatteryManager.BATTERY_PLUGGED_AC -> "Мережа 220 В"
                BatteryManager.BATTERY_PLUGGED_USB -> "USB"
                BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Бездротова"
                else -> "Батарея"
            },
            temperatureC = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0,
            voltageMv = i.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0),
            health = health,
            currentMa = current
        )
    }
}
