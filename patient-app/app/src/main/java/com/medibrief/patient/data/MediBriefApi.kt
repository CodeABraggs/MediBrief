package com.medibrief.patient.data

import okhttp3.MultipartBody
import okhttp3.ResponseBody
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Streaming

/** The backend's patient endpoints, as a Retrofit interface. */
interface MediBriefApi {

    @GET("api/patient/profile")
    suspend fun healthProfile(): HealthProfile

    @PUT("api/patient/profile")
    suspend fun saveHealthProfile(@Body profile: HealthProfile): HealthProfile

    @POST("api/auth/login")
    suspend fun login(@Body body: LoginRequest): AuthResponse

    @POST("api/auth/register/patient")
    suspend fun register(@Body body: RegisterPatientRequest): AuthResponse

    @GET("api/doctors")
    suspend fun doctors(): List<Doctor>

    @GET("api/reports")
    suspend fun reports(): List<Report>

    @Multipart
    @POST("api/reports")
    suspend fun uploadReport(@Part file: MultipartBody.Part): Report

    @Streaming
    @GET("api/reports/{id}/file")
    suspend fun reportFile(@Path("id") id: Long): ResponseBody

    /** Parts: doctorId, audio OR description, and zero or more reportIds. */
    @Multipart
    @POST("api/visits")
    suspend fun createVisit(@Part parts: List<MultipartBody.Part>): Visit

    @GET("api/visits")
    suspend fun visits(): List<Visit>

    @GET("api/visits/{id}")
    suspend fun visit(@Path("id") id: Long): Visit

    @POST("api/visits/{id}/answers")
    suspend fun answerByText(@Path("id") id: Long, @Body body: AnswerRequest): Visit

    @Multipart
    @POST("api/visits/{id}/answers")
    suspend fun answerByVoice(@Path("id") id: Long, @Part audio: MultipartBody.Part): Visit

    @GET("api/visits/{id}/review")
    suspend fun review(@Path("id") id: Long): Review

    /** Sends the visit to the doctor, with the patient's corrections. */
    @POST("api/visits/{id}/submit")
    suspend fun submit(@Path("id") id: Long, @Body body: SubmitRequest): Visit

    /** Continue a visit that failed part-way (e.g. the AI service was busy). */
    @POST("api/visits/{id}/retry")
    suspend fun retryVisit(@Path("id") id: Long): Visit
}
