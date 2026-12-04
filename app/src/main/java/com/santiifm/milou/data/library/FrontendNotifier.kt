package com.santiifm.milou.data.library

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Environment
import android.provider.DocumentsContract
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Tells frontends that the library changed.
 *
 * Frontends that read the library through the Storage Access Framework (Cocoon, for one) watch the folders'
 * document URIs, e.g. `content://com.android.externalstorage.documents/tree/primary%3AROMs/document/primary%3AROMs%2Fpsx/children`,
 * and rescan when those change. Files written with plain file access don't touch those URIs, so this sends the
 * change notifications itself. Android only lets an app notify URIs of the storage provider it holds a grant for:
 * that is the ROMs folder grant the settings screen asks for. Without it, frontends still see new games on their
 * next scan (Cocoon scans when it comes back to the foreground).
 */
@Singleton
class FrontendNotifier @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    fun libraryChanged(root: File, platformDirs: Collection<String>, newFiles: List<File>) {
        if (newFiles.isNotEmpty()) {
            try {
                MediaScannerConnection.scanFile(context, newFiles.map { it.absolutePath }.toTypedArray(), null, null)
            } catch (e: Exception) {
                Log.w(TAG, "Media scan failed: ${e.message}")
            }
        }

        val storage = Environment.getExternalStorageDirectory().absolutePath.trimEnd('/')
        val rootPath = root.absolutePath.trimEnd('/')
        if (!rootPath.startsWith("$storage/")) return
        val treeDocId = "primary:" + rootPath.removePrefix("$storage/")
        val treeUri = DocumentsContract.buildTreeDocumentUri(AUTHORITY, treeDocId)
        var sent = 0
        for (dir in listOf("") + platformDirs.distinct()) {
            val docId = if (dir.isEmpty()) treeDocId else "$treeDocId/$dir"
            for (uri in listOf(
                DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId),
                DocumentsContract.buildDocumentUriUsingTree(treeUri, docId),
            )) {
                try {
                    context.contentResolver.notifyChange(uri, null)
                    sent++
                } catch (e: SecurityException) {
                    Log.i(TAG, "No storage grant to notify $uri (pick the ROMs folder in settings): ${e.message}")
                    return
                } catch (e: Exception) {
                    Log.w(TAG, "notifyChange failed for $uri: ${e.message}")
                }
            }
        }
        Log.i(TAG, "Notified $sent library URIs for $platformDirs")
    }

    companion object {
        private const val TAG = "FrontendNotifier"
        const val AUTHORITY = "com.android.externalstorage.documents"
    }
}
