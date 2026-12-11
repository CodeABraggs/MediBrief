package com.medibrief.patient.data

import android.util.AtomicFile
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.asRequestBody
import okio.buffer
import okio.sink
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID

@Serializable
internal data class DraftAudio(val fileName: String, val name: String, val contentType: String?, val bytes: Long)

@Serializable
internal data class GuidedVisitDraft(
    val id: String,
    val doctor: Doctor,
    val step: String,
    val source: String,
    val typedText: String = "",
    val previousIntake: PreviousIntake? = null,
    val audioFiles: List<DraftAudio> = emptyList(),
    val recordingName: String? = null,
    val recordingSeconds: Int = 0,
    val reportIds: Set<Long> = emptySet(),
    val reportsLoaded: Boolean = false,
    val includeCurrentProfile: Boolean? = null,
    val historyIds: Set<Long> = emptySet(),
    val historyDraft: HealthProfile? = null,
    val historyLabel: String = "",
    val documentSections: Map<Long, IntakeCategory> = emptyMap(),
)

@Serializable
internal data class PendingAnswerDraft(
    val question: String,
    val questionsAsked: Int,
    val clarification: Boolean,
    val typing: Boolean,
    val text: String,
    val recordingName: String?,
    val recordingSeconds: Int,
)

@Serializable
internal data class ReviewEdits(val description: String, val answers: Map<Int, String>)

/** The pre-upload intake stays in private, non-backed-up storage scoped to this server and user. */
internal class IntakeDraftStore(root: File, server: String, userId: Long) {
    private val serverKey = MessageDigest.getInstance("SHA-256").digest(server.toByteArray())
        .joinToString("") { "%02x".format(it) }
    private val accountDirectory = File(root, "intake-drafts/$serverKey/$userId")
    val directory = File(accountDirectory, "intake")
    private val snapshot = DraftFile(File(directory, "draft.json"), GuidedVisitDraft.serializer())

    fun load(): GuidedVisitDraft? = snapshot.load()

    fun save(draft: GuidedVisitDraft) = snapshot.save(draft)

    fun stages(visitId: Long) = VisitStageDrafts(File(accountDirectory, "visits/$visitId"))

    fun addAudio(audio: VisitAudioFile): DraftAudio {
        directory.mkdirs()
        val file = File(directory, "${UUID.randomUUID()}.audio")
        try {
            file.sink().buffer().use { audio.body.writeTo(it) }
            return DraftAudio(file.name, audio.name, audio.body.contentType()?.toString(), file.length())
        } catch (e: IOException) {
            file.delete()
            throw AppException("Could not save the audio file to this device.")
        }
    }

    fun audio(metadata: DraftAudio): VisitAudioFile? = file(metadata.fileName)?.let { file ->
        VisitAudioFile(metadata.name, file.asRequestBody(metadata.contentType?.toMediaTypeOrNull()))
    }

    fun file(name: String?): File? = draftAudioFile(directory, name)

    fun discard() {
        directory.deleteRecursively()
    }
}

internal class VisitStageDrafts(private val directory: File) {
    val recordings = File(directory, "recordings")
    val answer = DraftFile(File(directory, "answer.json"), PendingAnswerDraft.serializer())
    val review = DraftFile(File(directory, "review.json"), ReviewEdits.serializer())

    fun recording(name: String?) = draftAudioFile(recordings, name)

    fun discard() {
        directory.deleteRecursively()
    }
}

private val safeAudioName = Regex("[a-zA-Z0-9-]+\\.(audio|m4a)")

private fun draftAudioFile(directory: File, name: String?) = name?.takeIf(safeAudioName::matches)
    ?.let { File(directory, it) }?.takeIf { it.isFile }

internal class DraftFile<T>(private val file: File, private val serializer: KSerializer<T>) {
    private val snapshot = AtomicFile(file)
    private val json = Json { ignoreUnknownKeys = true }

    fun load(): T? = runCatching { json.decodeFromString(serializer, snapshot.readFully().decodeToString()) }.getOrNull()

    fun save(draft: T) {
        file.parentFile?.mkdirs()
        val bytes = json.encodeToString(serializer, draft).encodeToByteArray()
        val output = snapshot.startWrite()
        try {
            output.write(bytes)
            snapshot.finishWrite(output)
        } catch (e: IOException) {
            snapshot.failWrite(output)
            throw e
        }
    }

    fun remove() = snapshot.delete()
}
