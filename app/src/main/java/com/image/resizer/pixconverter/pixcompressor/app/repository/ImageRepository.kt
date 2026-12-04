package com.image.resizer.pixconverter.pixcompressor.app.repository

import android.content.Context
import android.net.Uri
import com.image.resizer.pixconverter.pixcompressor.app.models.ImageInfo
import com.image.resizer.pixconverter.pixcompressor.app.utils.BitmapUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ImageRepository(private val context: Context) {

    suspend fun getImageInfo(uri: Uri): ImageInfo = withContext(Dispatchers.IO) {
        val name = FileUtils.getFileName(context, uri)
        val size = FileUtils.getFileSize(context, uri)
        val mimeType = FileUtils.getMimeType(context, uri)
        val (width, height) = com.image.resizer.pixconverter.pixcompressor.app.utils.UniversalImageDecoder
            .getDimensions(context, uri)
        val format = FileUtils.getExtension(name).uppercase()
        ImageInfo(
            uri = uri,
            name = name,
            size = size,
            width = width,
            height = height,
            mimeType = mimeType,
            format = format,
            dateModified = System.currentTimeMillis()
        )
    }

    suspend fun getImagesInfo(uris: List<Uri>): List<ImageInfo> = withContext(Dispatchers.IO) {
        uris.map { getImageInfo(it) }
    }
}
