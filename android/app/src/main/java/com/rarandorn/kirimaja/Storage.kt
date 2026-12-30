package com.rarandorn.kirimaja

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

class Storage(private val ctx: Context) {
    private val prefs = ctx.getSharedPreferences("kirimaja", Context.MODE_PRIVATE)

    fun treeUri(): Uri? = prefs.getString("tree_uri", null)?.let { Uri.parse(it) }

    fun setTree(uri: Uri) {
        prefs.edit().putString("tree_uri", uri.toString()).apply()
    }

    fun folderLabel(): String {
        val t = treeUri() ?: return "Penyimpanan aplikasi (belum pilih folder)"
        val id = try { DocumentsContract.getTreeDocumentId(t) } catch (e: Exception) { return "Folder pilihan" }
        val dec = try { Uri.decode(id) } catch (e: Exception) { id }
        val last = dec.substringAfterLast(':').substringAfterLast('/')
        val prefix = if (dec.startsWith("primary:")) "Penyimpanan internal" else if (dec.contains(":")) "Kartu SD / eksternal" else "Folder"
        return if (last.isEmpty()) prefix else "$prefix > $last"
    }

    fun open(name: String): OutputStream? {
        val tree = treeUri()
        if (tree != null) {
            try {
                val existing = children(tree)
                var candidate = name
                var i = 1
                while (existing.contains(candidate)) {
                    candidate = suffix(name, i)
                    i++
                }
                val docUri = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
                val newUri = DocumentsContract.createDocument(ctx.contentResolver, docUri, "application/octet-stream", candidate)
                if (newUri != null) {
                    val os = ctx.contentResolver.openOutputStream(newUri, "w")
                    if (os != null) return os
                }
            } catch (_: Exception) { }
        }
        val dir = ctx.getExternalFilesDir("KirimAja") ?: File(ctx.filesDir, "KirimAja")
        dir.mkdirs()
        var f = File(dir, name)
        var i = 1
        while (f.exists()) {
            f = File(dir, suffix(name, i))
            i++
        }
        return try { FileOutputStream(f) } catch (e: Exception) { null }
    }

    private fun children(tree: Uri): List<String> {
        val out = ArrayList<String>()
        try {
            val id = DocumentsContract.getTreeDocumentId(tree)
            val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
            val c = ctx.contentResolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
            c?.use { cur ->
                while (cur.moveToNext()) {
                    val n = cur.getString(0)
                    if (n != null) out.add(n)
                }
            }
        } catch (_: Exception) { }
        return out
    }

    private fun suffix(name: String, i: Int): String {
        val dot = name.lastIndexOf('.')
        return if (dot > 0) name.substring(0, dot) + " (" + i + ")" + name.substring(dot) else name + " (" + i + ")"
    }
}
