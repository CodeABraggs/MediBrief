package com.medibrief.patient.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.buffer
import okio.source
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

/** A friendly error the screens can show directly. */
class AppException(message: String) : Exception(message)

class VisitAudioFile internal constructor(val name: String, internal val body: RequestBody) {
    val size: Long get() = body.contentLength()
}

private const val MAX_UPLOAD_FILE_BYTES = 15L * 1024 * 1024
internal const val MAX_VISIT_AUDIO_TOTAL_BYTES = 60L * 1024 * 1024
private data class PickedFile(val name: String?, val mime: MediaType, val bytes: ByteArray)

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
    suspend fun uploadReport(uri: Uri, category: IntakeCategory? = null) = call {
        val (name, mime, bytes) = withContext(Dispatchers.IO) { readSelectedFile(uri) }
        val report = api().uploadReport(
            MultipartBody.Part.createFormData("file", name ?: "report", bytes.toRequestBody(mime)),
            category?.name?.toRequestBody())
        // Keep a copy on the phone straight away, so it opens even without internet.
        withContext(Dispatchers.IO) {
            try { localReports.save(report, bytes) } catch (_: IOException) {
                // The upload succeeded. The report viewer can fetch it from the server.
            }
        }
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

    suspend fun healthHistory() = call { api().healthHistory() }

    suspend fun saveHealthHistory(label: String, profile: HealthProfile) = call {
        api().saveHealthHistory(NewHealthHistoryVersion(label, profile))
    }

    suspend fun visits() = call { api().visits() }

    suspend fun visit(id: Long) = call { api().visit(id) }

    suspend fun discardVisitDraft(id: Long) = call { api().discardVisitDraft(id) }

    internal fun intakeDraftStore(): IntakeDraftStore? = session.session.value?.userId?.let { userId ->
        IntakeDraftStore(context.noBackupFilesDir, session.serverUrl, userId)
    }

    suspend fun previousIntakes() = call { api().previousIntakes() }

    suspend fun downloadRecording(visitId: Long, number: Int, destination: File) = call {
        withContext(Dispatchers.IO) {
            api().visitRecording(visitId, number).use { body ->
                body.byteStream().use { input -> destination.outputStream().use { input.copyTo(it) } }
            }
        }
    }

    suspend fun visitSummary(id: Long) = call { api().visitSummary(id) }

    suspend fun importVisitAudio(uri: Uri): VisitAudioFile = withContext(Dispatchers.IO) {
        val (name, mime, bytes) = readSelectedFile(uri)
        VisitAudioFile(name ?: "recording", bytes.toRequestBody(mime))
    }

    private fun readSelectedFile(uri: Uri): PickedFile {
        val resolver = context.contentResolver
        try {
            val bytes = resolver.openInputStream(uri)?.source()?.buffer()?.use { source ->
                if (source.request(MAX_UPLOAD_FILE_BYTES + 1)) {
                    throw AppException("Choose a file that is 15 MB or smaller.")
                }
                source.readByteArray()
            } ?: throw AppException("Could not open this file. Choose another file.")
            if (bytes.isEmpty()) throw AppException("The file is empty. Choose another file.")
            val name = displayName(uri)?.takeIf { it.isNotBlank() }
            val mime = resolver.getType(uri)?.toMediaTypeOrNull() ?: "application/octet-stream".toMediaType()
            return PickedFile(name, mime, bytes)
        } catch (e: IOException) {
            throw AppException("Could not read this file. Choose another file.")
        } catch (e: SecurityException) {
            throw AppException("Could not access this file. Choose another file.")
        }
    }

    suspend fun createVisit(doctorId: Long, audio: File?, importedAudio: List<VisitAudioFile>, description: String?,
                            reportIds: List<Long>, previousVisitId: Long?, includeCurrentProfile: Boolean,
                            healthHistoryIds: List<Long>, clientDraftId: String? = null) = call {
        val parts = mutableListOf(MultipartBody.Part.createFormData("doctorId", doctorId.toString()))
        if (audio != null) parts += audioPart(audio)
        importedAudio.forEach { file ->
            parts += MultipartBody.Part.createFormData("audio", file.name, file.body)
        }
        if (!description.isNullOrBlank()) parts += MultipartBody.Part.createFormData("description", description.trim())
        if (previousVisitId != null) parts += MultipartBody.Part.createFormData("previousVisitId", previousVisitId.toString())
        reportIds.forEach { parts += MultipartBody.Part.createFormData("reportIds", it.toString()) }
        parts += MultipartBody.Part.createFormData("includeCurrentProfile", includeCurrentProfile.toString())
        healthHistoryIds.forEach { parts += MultipartBody.Part.createFormData("healthHistoryIds", it.toString()) }
        if (clientDraftId != null) parts += MultipartBody.Part.createFormData("clientDraftId", clientDraftId)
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
