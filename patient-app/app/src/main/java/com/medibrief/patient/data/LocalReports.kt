package com.medibrief.patient.data

import android.content.Context
import java.io.File
import java.io.InputStream

/**
 * Keeps the patient's reports ON THE PHONE, in the app's private storage (not the cache,
 * so Android does not delete them). A report uploaded from this phone is saved here at
 * once; a report from another phone is saved the first time it is opened. After that,
 * it opens without internet.
 *
 * It also remembers which reports the patient marked "Add to my next visit". Those are
 * already ticked when they start the next consultation.
 */
class LocalReports(context: Context) {

    private val dir = File(context.filesDir, "reports").apply { mkdirs() }
    private val prefs = context.getSharedPreferences("medibrief.reports", Context.MODE_PRIVATE)

    // ---- files ----

    fun file(report: Report): File = File(dir, "report-${report.id}.${if (report.isPdf) "pdf" else "img"}")

    fun isSaved(report: Report): Boolean = file(report).let { it.exists() && it.length() > 0 }

    fun save(report: Report, bytes: ByteArray): File = file(report).also { it.writeBytes(bytes) }

    fun save(report: Report, input: InputStream): File = file(report).also { f ->
        input.use { inp -> f.outputStream().use { inp.copyTo(it) } }
    }

    /** For the photo viewer, which only knows the report id (photos are saved as .img). */
    fun imageFile(reportId: Long): File = File(dir, "report-$reportId.img")

    // ---- "add to my next visit" ----

    fun nextVisitIds(): Set<Long> =
        prefs.getStringSet(KEY_NEXT, emptySet())!!.mapNotNull { it.toLongOrNull() }.toSet()

    fun setForNextVisit(reportId: Long, add: Boolean) {
        val ids = nextVisitIds().toMutableSet()
        if (add) ids += reportId else ids -= reportId
        prefs.edit().putStringSet(KEY_NEXT, ids.map { it.toString() }.toSet()).apply()
    }

    /** After a visit is sent, the reports used in it are no longer "for the next visit". */
    fun clearForNextVisit(reportIds: Collection<Long>) {
        val ids = nextVisitIds() - reportIds.toSet()
        prefs.edit().putStringSet(KEY_NEXT, ids.map { it.toString() }.toSet()).apply()
    }

    private companion object {
        const val KEY_NEXT = "nextVisit"
    }
}
