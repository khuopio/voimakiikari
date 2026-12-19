package fi.voimakiikari.app.data

import okhttp3.ResponseBody
import retrofit2.http.GET
import retrofit2.http.Query

/**
 * The cache server. Responses are taken as raw JSON so the repository can store exactly
 * what the server sent in Room and parse it in one place.
 */
interface VoimakiikariApi {
    @GET("snapshot")
    suspend fun snapshot(): ResponseBody

    @GET("history")
    suspend fun history(
        @Query("series") series: String,
        @Query("range") range: String,
    ): ResponseBody

    /** Outages in force now and starting within [days] days (1–30). */
    @GET("outages")
    suspend fun outages(@Query("days") days: Int): ResponseBody
}
