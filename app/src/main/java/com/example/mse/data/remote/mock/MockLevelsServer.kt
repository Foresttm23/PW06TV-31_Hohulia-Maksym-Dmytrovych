package com.example.mse.data.remote.mock

import com.example.mse.data.remote.LevelsDto
import com.google.gson.Gson
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.sin

// Імітація SCADA-ендпоінта GET /api/levels/{unit}: затримка мережі ~0,7 с, кожен 4-й запит — 503,
// щоб на екрані й у тестах був видимий і успіх, і відмова сервера.
class MockLevelsServer(private val latencyMs: Long = 700, private val gson: Gson = Gson()) : Interceptor {
    private val calls = AtomicInteger()

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        Thread.sleep(latencyMs)
        val n = calls.incrementAndGet()
        val (code, body) = if (n % 4 == 0) {
            503 to "{\"error\":\"SCADA gateway overloaded\"}"
        } else {
            val t = System.currentTimeMillis() / 60_000.0
            200 to gson.toJson(
                LevelsDto(
                    unit = request.url.pathSegments.last(),
                    upstreamM = 80.55 + 0.1 * sin(t / 30),
                    downstreamM = 63.4 + 0.2 * sin(t / 17),
                    flowM3s = 760.0 + 25 * sin(t / 11),
                    timestamp = System.currentTimeMillis()
                )
            )
        }
        return Response.Builder()
            .request(request).protocol(Protocol.HTTP_1_1).code(code).message(if (code == 200) "OK" else "Service Unavailable")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()
    }
}
