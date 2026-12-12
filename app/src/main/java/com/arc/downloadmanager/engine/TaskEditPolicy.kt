package com.arc.downloadmanager.engine

import com.arc.downloadmanager.domain.model.DownloadStatus

/**
 * Pure decision logic for the Edit-task dialog. Kept side-effect free so it can be unit
 * tested on the JVM and reused by both the engine guard and the UI (to decide which
 * fields stay editable while a task runs).
 *
 * Field rules:
 *  - **filename** is safe at any time before COMPLETED: staging is keyed by task id and the
 *    merge/finalize steps re-read the fresh name.
 *  - **Wi-Fi policy and priority** are always editable: the engine enforces a new policy on a
 *    running task within one flush interval (parking it in WAITING_NETWORK when violated).
 *  - **URL and segment count** need a fully stopped task: changing either discards partial
 *    data (the URL points elsewhere; a new segment plan invalidates existing parts).
 */
object TaskEditPolicy {
    /** Which fields the caller wants to change; null = leave untouched. */
    data class Fields(
        val url: String? = null,
        val filename: String? = null,
        val segmentsPlanned: Int? = null,
    )

    sealed interface Verdict {
        /**
         * Edit may proceed. [resetProgress] when partial data must be discarded (the URL
         * actually changed).
         */
        data class Allowed(val resetProgress: Boolean) : Verdict

        data class Rejected(val reason: Reason) : Verdict
    }

    enum class Reason {
        /** URL/segments cannot change while the task runs; pause it first. */
        ACTIVE,

        /** Completed tasks are bound to their final file; restart instead. */
        COMPLETED,

        /** The proposed URL is empty or unsupported. */
        INVALID_URL,

        /** The proposed filename is blank. */
        INVALID_FILENAME,
    }

    /**
     * @param status current task status
     * @param oldUrl the stored task URL
     * @param oldSegments the stored segment plan (0/negative = Auto)
     * @param fields proposed changes (values already trimmed by the caller)
     */
    fun evaluate(
        status: DownloadStatus,
        oldUrl: String,
        oldSegments: Int,
        fields: Fields,
    ): Verdict {
        if (status == DownloadStatus.COMPLETED) return Verdict.Rejected(Reason.COMPLETED)
        fields.filename?.let { if (it.isBlank()) return Verdict.Rejected(Reason.INVALID_FILENAME) }
        val urlChanged = fields.url != null && fields.url != oldUrl
        val segmentsChanged = fields.segmentsPlanned != null && fields.segmentsPlanned != oldSegments
        if (status.isActive && (urlChanged || segmentsChanged)) return Verdict.Rejected(Reason.ACTIVE)
        fields.url?.let { url ->
            if (url.isBlank()) return Verdict.Rejected(Reason.INVALID_URL)
            if (!CookieScopePolicy.isSupportedUrl(url)) return Verdict.Rejected(Reason.INVALID_URL)
        }
        return Verdict.Allowed(resetProgress = urlChanged)
    }
}
