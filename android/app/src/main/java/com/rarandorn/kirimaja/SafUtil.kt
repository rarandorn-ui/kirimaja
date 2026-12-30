package com.rarandorn.kirimaja

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns

object SafUtil {

    fun nameOf(ctx: Context, uri: Uri): String {
        var n: String? = null
        try {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) n = c.getString(0)
            }
        } catch (_: Exception) { }
        return n ?: uri.lastPathSegment ?: "file.bin"
    }

    fun sizeOf(ctx: Context, uri: Uri): Long {
        var s = -1L
        try {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) s = c.getLong(0)
            }
        } catch (_: Exception) { }
        return s
    }

    fun listTree(ctx: Context, tree: Uri): ArrayList<SendItem> {
        val out = ArrayList<SendItem>()
        try {
            val rootId = DocumentsContract.getTreeDocumentId(tree)
            walk(ctx, tree, rootId, 0, out)
        } catch (_: Exception) { }
        return out
    }

    private fun walk(ctx: Context, tree: Uri, docId: String, depth: Int, out: ArrayList<SendItem>) {
        if (depth > 8 || out.size > 1000) return
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
        val proj = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE
        )
        val cursor = try { ctx.contentResolver.query(childrenUri, proj, null, null, null) } catch (e: Exception) { null } ?: return
        val dirs = ArrayList<String>()
        cursor.use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0) ?: continue
                val name = c.getString(1) ?: continue
                val mime = c.getString(2) ?: ""
                val size = if (c.isNull(3)) -1L else c.getLong(3)
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    dirs.add(id)
                } else {
                    val u = DocumentsContract.buildDocumentUriUsingTree(tree, id)
                    out.add(SendItem(u, name, size))
                }
            }
        }
        for (d in dirs) walk(ctx, tree, d, depth + 1, out)
    }
}
