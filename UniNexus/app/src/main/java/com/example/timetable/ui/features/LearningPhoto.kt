package com.example.timetable.ui.features

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import java.io.ByteArrayOutputStream
import java.util.Base64

/** 複製為有限大小的 JPEG，備份可攜，不依賴照片選取 URI 的永久授權。 */
object LearningPhoto {
    fun read(context: Context, uri: Uri): String {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        checkNotNull(resolver.openInputStream(uri)).use { BitmapFactory.decodeStream(it, null, bounds) }
        require(bounds.outWidth in 1..50000 && bounds.outHeight in 1..50000) { "無法讀取這張照片" }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1200) sample *= 2
        val raw = checkNotNull(checkNotNull(resolver.openInputStream(uri)).use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        }) { "照片格式不支援" }
        val orientation = runCatching { checkNotNull(resolver.openInputStream(uri)).use {
            ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val matrix = Matrix().apply {
            when (orientation) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> setScale(-1f, 1f)
                ExifInterface.ORIENTATION_ROTATE_180 -> setRotate(180f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> setScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> { setRotate(90f); postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_ROTATE_90 -> setRotate(90f)
                ExifInterface.ORIENTATION_TRANSVERSE -> { setRotate(270f); postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_ROTATE_270 -> setRotate(270f)
            }
        }
        val decoded = if (matrix.isIdentity) raw else Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
        if (decoded !== raw) raw.recycle()
        var work = Bitmap.createBitmap(decoded.width, decoded.height, Bitmap.Config.ARGB_8888)
        try {
            Canvas(work).apply { drawColor(Color.WHITE); drawBitmap(decoded, 0f, 0f, null) }
            var quality = 80
            var bytes: ByteArray
            while (true) {
                bytes = ByteArrayOutputStream().use { output ->
                    check(work.compress(Bitmap.CompressFormat.JPEG, quality, output))
                    output.toByteArray()
                }
                if (bytes.size <= 240000) break
                if (quality > 45) quality -= 15
                else {
                    require(minOf(work.width, work.height) > 160) { "照片過大，請裁切後再選取" }
                    val smaller = Bitmap.createScaledBitmap(work, (work.width * .75).toInt().coerceAtLeast(1),
                        (work.height * .75).toInt().coerceAtLeast(1), true)
                    work.recycle(); work = smaller
                }
            }
            return Base64.getEncoder().encodeToString(bytes)
        } finally { decoded.recycle(); work.recycle() }
    }
}

@Composable
fun LearningPhotoPreview(encoded: String) {
    if (encoded.isBlank()) return
    val bitmap = remember(encoded) {
        runCatching {
            require(encoded.length <= 350000)
            val bytes = Base64.getDecoder().decode(encoded)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            require(bounds.outWidth in 1..50000 && bounds.outHeight in 1..50000)
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1200) sample *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        }.getOrNull()
    }
    DisposableEffect(bitmap) { onDispose { bitmap?.recycle() } }
    if (bitmap != null) Image(bitmap.asImageBitmap(), contentDescription = "錯題照片",
        modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp), contentScale = ContentScale.Fit)
    else Text("照片無法顯示，文字紀錄仍保留。")
}
