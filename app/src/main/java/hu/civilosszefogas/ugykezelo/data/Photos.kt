package hu.civilosszefogas.ugykezelo.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.max

object Photos {
    fun import(context: Context, uri: Uri): ByteArray {
        val file = File.createTempFile("photo-", ".input", context.cacheDir)
        try {
            context.contentResolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "A fénykép nem nyitható meg." }
                file.outputStream().use { output ->
                    val buffer = ByteArray(16384); var total = 0L
                    while (true) { val n = input.read(buffer); if (n < 0) break; total += n; require(total <= 30L * 1024 * 1024) { "Legfeljebb 30 MB-os kép választható." }; output.write(buffer, 0, n) }
                }
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            require(bounds.outWidth > 0 && bounds.outHeight > 0 && bounds.outWidth.toLong() * bounds.outHeight <= 120_000_000) { "Nem támogatott vagy túl nagy felbontású kép." }
            val options = BitmapFactory.Options().apply {
                inSampleSize = 1
                while (max(bounds.outWidth, bounds.outHeight) / inSampleSize > 3840) inSampleSize *= 2
            }
            var bitmap = requireNotNull(BitmapFactory.decodeFile(file.absolutePath, options)) { "A fénykép nem olvasható." }
            val orientation = runCatching { ExifInterface(file.absolutePath).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }.getOrDefault(1)
            val matrix = Matrix().apply {
                when (orientation) {
                    2 -> setScale(-1f, 1f); 3 -> setRotate(180f); 4 -> setScale(1f, -1f)
                    5 -> { setRotate(90f); postScale(-1f, 1f) }; 6 -> setRotate(90f)
                    7 -> { setRotate(-90f); postScale(-1f, 1f) }; 8 -> setRotate(-90f)
                }
            }
            if (!matrix.isIdentity) {
                val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
                if (rotated !== bitmap) bitmap.recycle(); bitmap = rotated
            }
            val longest = max(bitmap.width, bitmap.height)
            if (longest > 1920) {
                val resized = Bitmap.createScaledBitmap(bitmap, max(1, bitmap.width * 1920 / longest), max(1, bitmap.height * 1920 / longest), true)
                if (resized !== bitmap) bitmap.recycle(); bitmap = resized
            }
            return try { ByteArrayOutputStream().apply { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 85, this)) }.toByteArray() }
            finally { bitmap.recycle() }
        } finally { file.delete() }
    }
}
