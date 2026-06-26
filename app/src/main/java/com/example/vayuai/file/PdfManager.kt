package com.example.vayuai.file

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File

object PdfManager {

    /**
     * PDF dhundo — pehle direct file system, phir MediaStore
     */
    fun findPdf(context: Context, rawQuery: String): File? {
        val pdfName = cleanQuery(rawQuery)
        if (pdfName.isBlank()) {
            Toast.makeText(context, "PDF ka naam samajh nahi aaya", Toast.LENGTH_SHORT).show()
            return null
        }

        // Method 1: Direct Downloads folder (Android 9 and below + legacy)
        val direct = findInDownloads(pdfName)
        if (direct != null) return direct

        // Method 2: MediaStore (Android 10+)
        val mediaStore = findViaMediaStore(context, pdfName)
        if (mediaStore != null) return mediaStore

        // Method 3: Alternate paths
        val alt = findInAlternatePaths(pdfName)
        if (alt != null) return alt

        // Debug: available PDFs dikhado
        val all = listAllPdfs(context)
        val msg = if (all.isEmpty()) "Phone mein koi PDF nahi hai"
        else "'$pdfName' nahi mili. Available: ${all.take(5).joinToString(", ")}"
        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
        return null
    }

    /**
     * Voice text se sirf PDF name nikaalo
     * "vayu cc pdf open karo" → "cc"
     * "english pdf bhejo" → "english"
     */
    private fun cleanQuery(raw: String): String {
        return raw.lowercase()
            .replace("vayu", "")
            .replace("pdf", "")
            .replace("file", "")
            .replace("document", "")
            .replace("open", "")
            .replace("karo", "")
            .replace("kar", "")
            .replace("de", "")
            .replace("do", "")
            .replace("dikhao", "")
            .replace("kholo", "")
            .replace("show", "")
            .replace("bhejo", "")
            .replace("send", "")
            .replace("share", "")
            .replace("sign", "")
            .replace("forward", "")
            .replace("ko", "")
            .replace("waali", "")
            .replace("wala", "")
            .replace("hai", "")
            .replace("ka", "")
            .replace("ke", "")
            .replace("ki", "")
            .replace("पीडीएफ", "")
            .replace("फाइल", "")
            .replace("खोलो", "")
            .replace("दिखाओ", "")
            .replace("भेजो", "")
            .replace("कर", "")
            .replace("दे", "")
            .replace("दो", "")
            .trim()
            .replace(Regex("\\s+"), " ")
    }

    private fun findInDownloads(query: String): File? {
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        if (!dir.exists() || !dir.isDirectory) return null

        val pdfs = dir.listFiles { f ->
            f != null && f.isFile && f.extension.equals("pdf", ignoreCase = true)
        } ?: return null

        // Exact match
        pdfs.find { it.nameWithoutExtension.equals(query, ignoreCase = true) }?.let { return it }
        // Contains
        pdfs.find { it.nameWithoutExtension.lowercase().contains(query.lowercase()) }?.let { return it }
        // Reverse
        pdfs.find { query.lowercase().contains(it.nameWithoutExtension.lowercase()) }?.let { return it }

        return null
    }

    private fun findViaMediaStore(context: Context, query: String): File? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null

        val projection = arrayOf(MediaStore.Files.FileColumns.DATA, MediaStore.Files.FileColumns.DISPLAY_NAME)
        val selection = "${MediaStore.Files.FileColumns.MIME_TYPE} = ?"
        val args = arrayOf("application/pdf")

        context.contentResolver.query(
            MediaStore.Files.getContentUri("external"),
            projection, selection, args, null
        )?.use { cursor ->
            val dataIdx = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATA)
            val nameIdx = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)

            while (cursor.moveToNext()) {
                val path = cursor.getString(dataIdx) ?: continue
                val name = cursor.getString(nameIdx) ?: continue
                val file = File(path)

                if (!file.exists()) continue

                if (nameWithoutExt(name).equals(query, ignoreCase = true)) return file
                if (nameWithoutExt(name).lowercase().contains(query.lowercase())) return file
                if (query.lowercase().contains(nameWithoutExt(name).lowercase())) return file
            }
        }
        return null
    }

    private fun findInAlternatePaths(query: String): File? {
        val paths = listOf(
            "/storage/emulated/0/Download",
            "/sdcard/Download",
            Environment.getExternalStorageDirectory().absolutePath + "/Download"
        )
        for (path in paths) {
            val dir = File(path)
            if (!dir.exists() || !dir.isDirectory) continue

            val files = dir.listFiles { f ->
                f != null && f.isFile && f.extension.equals("pdf", ignoreCase = true)
            } ?: continue

            files.find { it.nameWithoutExtension.equals(query, ignoreCase = true) }?.let { return it }
            files.find { it.nameWithoutExtension.lowercase().contains(query.lowercase()) }?.let { return it }
        }
        return null
    }

    private fun nameWithoutExt(filename: String): String {
        return filename.substringBeforeLast(".", filename)
    }

    fun openPdf(context: Context, file: File): Boolean {
        if (!file.exists()) {
            Toast.makeText(context, "File exist nahi karti", Toast.LENGTH_SHORT).show()
            return false
        }

        return try {
            val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
            } else {
                Uri.fromFile(file)
            }

            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/pdf")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }

            context.startActivity(intent)
            true
        } catch (e: Exception) {
            e.printStackTrace()
            Toast.makeText(context, "Open nahi ho raha: ${e.message}", Toast.LENGTH_SHORT).show()
            false
        }
    }

    fun listAllPdfs(context: Context): List<String> {
        val names = mutableListOf<String>()

        // Direct
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        if (dir.exists()) {
            dir.listFiles { f ->
                f != null && f.isFile && f.extension.equals("pdf", ignoreCase = true)
            }?.forEach { names.add(it.name) }
        }

        // MediaStore
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val projection = arrayOf(MediaStore.Files.FileColumns.DISPLAY_NAME)
            context.contentResolver.query(
                MediaStore.Files.getContentUri("external"),
                projection,
                "${MediaStore.Files.FileColumns.MIME_TYPE} = ?",
                arrayOf("application/pdf"),
                null
            )?.use { c ->
                val idx = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
                while (c.moveToNext()) names.add(c.getString(idx))
            }
        }

        return names.distinct()
    }
}