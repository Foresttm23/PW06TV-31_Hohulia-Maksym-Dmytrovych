package com.example.mse.data.remote

import com.google.gson.annotations.SerializedName
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.GET
import retrofit2.http.Path
import java.io.IOException
import java.util.concurrent.TimeUnit

data class LevelsDto(
    val unit: String,
    @SerializedName("upstream_m") val upstreamM: Double,
    @SerializedName("downstream_m") val downstreamM: Double,
    @SerializedName("flow_m3s") val flowM3s: Double,
    val timestamp: Long
)

interface LevelsApi {
    @GET("api/levels/{unit}")
    suspend fun levels(@Path("unit") unit: String): LevelsDto
}

class LevelSourceException(message: String) : Exception(message)

interface LevelSource {
    suspend fun current(unit: String): LevelsDto
}

class RemoteLevelSource(private val api: LevelsApi) : LevelSource {
    override suspend fun current(unit: String): LevelsDto = try {
        api.levels(unit)
    } catch (e: HttpException) {
        throw LevelSourceException("SCADA відповіла ${e.code()} — спробуйте ще раз")
    } catch (e: IOException) {
        throw LevelSourceException("Немає зв'язку з SCADA")
    }

    companion object {
        fun create(server: Interceptor): RemoteLevelSource = RemoteLevelSource(
            Retrofit.Builder()
                .baseUrl("https://scada.hydro-ges.mock/")
                .client(OkHttpClient.Builder().callTimeout(10, TimeUnit.SECONDS).addInterceptor(server).build())
                .addConverterFactory(GsonConverterFactory.create())
                .build()
                .create(LevelsApi::class.java)
        )
    }
}
