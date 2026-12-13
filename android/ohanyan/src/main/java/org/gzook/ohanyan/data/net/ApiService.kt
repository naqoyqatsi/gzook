package org.gzook.ohanyan.data.net

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Query
import org.gzook.ohanyan.data.model.LoginRequest

/**
 * The school portal token API, rooted at BuildConfig.API_BASE_URL
 * (".../api/{lang}/"). Every child has their own token, so it is passed per
 * call as `auth` ("Bearer <token>").
 */
interface ApiService {

    @POST("login")
    suspend fun login(@Body body: LoginRequest): JsonObject

    /** Weekly schedule grid. See Schedule.kt for the raw-array shape. */
    @GET("schedule")
    suspend fun schedule(@Header("Authorization") auth: String): JsonElement

    /**
     * Homework for one month of the current school year. `monthId` is the
     * calendar month number ("12" = December), as used by the web portal's
     * month filter.
     */
    @GET("task")
    suspend fun tasks(
        @Header("Authorization") auth: String,
        @Query("monthId") monthId: String,
    ): JsonElement

    /** The child's notifications, newest first. See Notification.kt for the item shape. */
    @GET("notification")
    suspend fun notifications(@Header("Authorization") auth: String): JsonElement

    /** Semesters for the absence filter. See Absence.kt. */
    @GET("filter/semester")
    suspend fun semesters(@Header("Authorization") auth: String): JsonElement

    /**
     * Missed lessons per subject in one semester, an id from [semesters]. The
     * id is required: without it the server answers 422. See Absence.kt.
     */
    @GET("absent")
    suspend fun absences(
        @Header("Authorization") auth: String,
        @Query("semesterId") semesterId: String,
    ): JsonElement

    /** Months for the journal filter. See Journal.kt. */
    @GET("filter/month")
    suspend fun months(@Header("Authorization") auth: String): JsonElement

    /** The journal for one month, an id from [months]. See Journal.kt. */
    @GET("journal/data/read")
    suspend fun journal(
        @Header("Authorization") auth: String,
        @Query("monthId") monthId: String,
    ): JsonElement
}
