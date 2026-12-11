package com.arc.downloadmanager.util

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.arc.downloadmanager.engine.FilenameDetector

/**
 * Single source of truth for opening and sharing downloaded files with other apps.
 *
 * Every dispatch uses the same MIME chain — extension-derived type first (servers and
 * WebViews routinely mislabel payloads; GitHub serves .apk as application/octet-stream,
 * which used to break "invalid package" installs), the stored MIME second, generic last.
 * All entry points report why a launch failed so callers can surface feedback instead of
 * the old silent no-op when no viewer exists.
 */
object FileIntents {
    /** The MIME used to dispatch an open/share intent for [displayName]. */
    fun viewMime(
        displayName: String,
        storedMime: String?,
    ): String = FilenameDetector.guessMime(displayName) ?: storedMime?.takeIf { it.isNotBlank() } ?: "*/*"

    /**
     * One MIME for a collection (multi-file torrents): a shared concrete type when every file
     * agrees on one, the stored MIME when it is usable, generic otherwise.
     */
    fun collectionMime(
        displayNames: List<String>,
        storedMime: String?,
    ): String {
        if (displayNames.isEmpty()) return storedMime?.takeIf { it.isNotBlank() } ?: "*/*"
        val concrete = displayNames.map { FilenameDetector.guessMime(it) }.filterNotNull().distinct()
        return concrete.singleOrNull() ?: storedMime?.takeIf { it.isNotBlank() } ?: "*/*"
    }

    fun viewIntent(
        uri: Uri,
        displayName: String,
        storedMime: String?,
    ): Intent =
        Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, viewMime(displayName, storedMime))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

    /** ACTION_SEND for one file, ACTION_SEND_MULTIPLE for a multi-file payload, wrapped in a chooser. */
    fun shareIntent(
        uris: List<Uri>,
        displayNames: List<String>,
        storedMime: String?,
    ): Intent {
        val mime = if (uris.size <= 1) viewMime(displayNames.firstOrNull() ?: "", storedMime) else collectionMime(displayNames, storedMime)
        val send =
            if (uris.size <= 1) {
                Intent(Intent.ACTION_SEND).apply {
                    type = mime
                    putExtra(Intent.EXTRA_STREAM, uris.first())
                }
            } else {
                Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                    type = mime
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
                }
            }
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return Intent.createChooser(send, null)
    }

    /** Outcome of handing an intent to the system. */
    sealed interface LaunchResult {
        /** Another app took the intent. */
        data object Ok : LaunchResult

        /** No installed app can handle this file type. */
        data object NoApp : LaunchResult

        /** The file is missing or the system refused the launch. */
        data object Failed : LaunchResult
    }

    fun launch(
        context: Context,
        intent: Intent,
    ): LaunchResult =
        try {
            context.startActivity(intent)
            LaunchResult.Ok
        } catch (noApp: ActivityNotFoundException) {
            LaunchResult.NoApp
        } catch (failure: Exception) {
            LaunchResult.Failed
        }
}
