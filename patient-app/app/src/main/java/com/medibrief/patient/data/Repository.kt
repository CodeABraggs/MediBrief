package com.medibrief.patient.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

/** A friendly error the screens can show directly. */
class AppException(message: String) : Exception(message)

/**
 * The only class that talks to the backend. Screens call these suspend functions;
 * any failure is turned into an [AppException] with a plain-English message.
 */
class Repository(private val context: Context, val session: SessionStore) {

    /** Copies of the reports kept on this phone, and the "add to my next visit" choices. */
    val localReports = LocalReports(context)

    private val json = Json { ignoreUnknownKeys = true }
    private var api: MediBriefApi? = null
    private var apiUrl: String? = null

    /** Built lazily, and rebuilt if the server address is changed on the login screen. */
    private fun api(): MediBriefApi {
        val url = session.serverUrl
        api?.let { if (url == apiUrl) return it }

        val addToken = Interceptor { chain ->
            val token = session.token
            val request = if (token == null) chain.request()
            else chain.request().newBuilder().header("Authorization", "Bearer $token").build()
            chain.proceed(request)
        }
        val client = OkHttpClient.Builder()
            .addInterceptor(addToken)
            .connectTimeout(15, TimeUnit.SECONDS)
            // The AI steps run inside the request and can take a minute or more.
            .readTimeout(180, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build()
        return Retrofit.Builder()
            .baseUrl(url)
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(MediBriefApi::class.java)
            .also { api = it; apiUrl = url }
    }

    // ---- auth ----

    suspend fun login(phone: String, password: String) = call {
        val auth = api().login(LoginRequest(phone.trim(), password))
        if (auth.role != "PATIENT") throw AppException("This app is for patients. Doctors use the website.")
        session.save(auth)
    }

    suspend fun register(request: RegisterPatientRequest) = call { session.save(api().register(request)) }

    fun logout() = session.clear()

    // ---- reports ----

    suspend fun reports() = call { api().reports() }

    /** Uploads a photo or PDF picked by the patient. */
    suspend fun uploadReport(uri: Uri) = call {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri) ?: "image/jpeg"
        val bytes = withContext(Dispatchers.IO) {
            resolver.openInputStream(uri)?.use { it.readBytes() }
        } ?: throw AppException("Could not read the selected file")
        val name = displayName(uri) ?: if (mime == "application/pdf") "report.pdf" else "report.jpg"
        val report = api().uploadReport(
            MultipartBody.Part.createFormData("file", name, bytes.toRequestBody(mime.toMediaType())))
        // Keep a copy on the phone straight away, so it opens even without internet.
        withContext(Dispatchers.IO) { localReports.save(report, bytes) }
        report
    }

    /**
     * The original report file on this phone. If it is not saved here yet (for example it was
     * uploaded from another phone), it is downloaded once and then kept.
     */
    suspend fun reportFile(report: Report): File {
        if (localReports.isSaved(report)) return localReports.file(report)
        return call {
            val body = api().reportFile(report.id)
            withContext(Dispatchers.IO) { localReports.save(report, body.byteStream()) }
        }
    }

    // ---- visits ----

    suspend fun doctors() = call { api().doctors() }

    suspend fun healthProfile() = call { api().healthProfile() }

    suspend fun saveHealthProfile(profile: HealthProfile) = call { api().saveHealthProfile(profile) }

    suspend fun visits() = call { api().visits() }

    suspend fun visit(id: Long) = call { api().visit(id) }

    suspend fun createVisit(doctorId: Long, audio: File?, description: String?, reportIds: List<Long>) = call {
        val parts = mutableListOf(MultipartBody.Part.createFormData("doctorId", doctorId.toString()))
        if (audio != null) parts += audioPart(audio)
        if (!description.isNullOrBlank()) parts += MultipartBody.Part.createFormData("description", description.trim())
        reportIds.forEach { parts += MultipartBody.Part.createFormData("reportIds", it.toString()) }
        api().createVisit(parts)
    }

    suspend fun answerByText(visitId: Long, text: String) = call { api().answerByText(visitId, AnswerRequest(text.trim())) }

    suspend fun answerByVoice(visitId: Long, audio: File) = call { api().answerByVoice(visitId, audioPart(audio)) }

    suspend fun retryVisit(visitId: Long) = call { api().retryVisit(visitId) }

    suspend fun review(visitId: Long) = call { api().review(visitId) }

    suspend fun submit(visitId: Long, request: SubmitRequest) = call { api().submit(visitId, request) }

    // ---- helpers ----

    private fun audioPart(file: File) =
        MultipartBody.Part.createFormData("audio", file.name, file.asRequestBody("audio/mp4".toMediaType()))

    private fun displayName(uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }

    /** Runs a network call and converts every kind of failure into a friendly message. */
    private suspend fun <T> call(block: suspend () -> T): T = try {
        block()
    } catch (e: AppException) {
        throw e
    } catch (e: HttpException) {
        if (e.code() == 401 && session.token != null) {
            session.clear() // token expired: back to login
            throw AppException("Please log in again.")
        }
        val message = e.response()?.errorBody()?.string()?.let {
            runCatching { json.decodeFromString(ErrorBody.serializer(), it).message }.getOrNull()
        }
        throw AppException(message ?: "Something went wrong (error ${e.code()}).")
    } catch (e: SocketTimeoutException) {
        throw AppException("The server is taking too long. Please check your visits in a minute.")
    } catch (e: IOException) {
        throw AppException("Cannot reach the server. Check your internet and the server address.")
    }
}
