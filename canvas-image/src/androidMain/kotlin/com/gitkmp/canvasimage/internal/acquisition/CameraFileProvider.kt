package com.gitkmp.canvasimage.internal.acquisition

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException

/**
 * Hands camera apps a write target inside the app's private cache.
 *
 * It replaces `FileProvider`, which needs an XML paths resource: Android resources of a
 * Kotlin-Multiplatform Android library are not visible to consuming apps with the current AGP,
 * so a resource-free provider is the portable option. Only files directly inside
 * `cache/canvasimage/` are reachable.
 */
internal class CameraFileProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val name = uri.lastPathSegment ?: throw FileNotFoundException(uri.toString())
        require(name == File(name).name && !name.startsWith(".")) { "Illegal file name" }
        val dir = File(requireNotNull(context).cacheDir, DIR)
        val file = File(dir, name)
        if (file.canonicalFile.parentFile != dir.canonicalFile) throw FileNotFoundException(uri.toString())
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode))
    }

    override fun getType(uri: Uri): String = "image/jpeg"
    override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?): Int = 0

    internal companion object {
        const val DIR = "canvasimage"
        fun authority(packageName: String) = "$packageName.canvasimage.camera"
        fun uriFor(packageName: String, file: File): Uri = Uri.parse("content://${authority(packageName)}/${file.name}")
    }
}
