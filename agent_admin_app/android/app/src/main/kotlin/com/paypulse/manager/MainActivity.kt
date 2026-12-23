package com.paypulse.manager

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel
import java.io.ByteArrayOutputStream
import kotlin.concurrent.thread
import kotlin.math.max

class MainActivity : FlutterActivity() {

    companion object {
        private const val CHANNEL = "com.paypulse.manager/device_actions"
        private const val REQ_PICK_ID_DOCUMENT = 5101
        private const val MAX_RAW_READ_BYTES = 20 * 1024 * 1024
        private const val OPTIMIZE_IMAGE_THRESHOLD_BYTES = 1500 * 1024
        private const val MAX_IMAGE_DIMENSION = 2048
        private const val MAX_UPLOAD_BYTES = 5 * 1024 * 1024
    }

    private var pendingPickResult: MethodChannel.Result? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        reapplyProtectionIfNeeded()
    }

    override fun onResume() {
        super.onResume()
        reapplyProtectionIfNeeded()
    }

    private fun reapplyProtectionIfNeeded() {
        val prefs = getSharedPreferences(ManagerDeviceAdminReceiver.PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(ManagerDeviceAdminReceiver.KEY_CLIENT_PROTECTED, false)) {
            ManagerDeviceAdminReceiver.applyProtection(this)
        }
    }

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, CHANNEL)
            .setMethodCallHandler { call, result ->
                when (call.method) {
                    "pickIdDocument" -> launchDocumentPicker(result)
                    "openExternalUrl" -> {
                        val url = call.argument<String>("url").orEmpty().trim()
                        result.success(openUrl(url))
                    }
                    "enforceClientProtection" -> {
                        result.success(enforceClientProtection())
                    }
                    "releaseClientProtection" -> {
                        ManagerDeviceAdminReceiver.releaseProtection(this)
                        result.success(true)
                    }
                    "getProtectionStatus" -> {
                        val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
                        val admin = ManagerDeviceAdminReceiver.component(this)
                        result.success(
                            mapOf(
                                "isAdminActive" to dpm.isAdminActive(admin),
                                "isDeviceOwner" to dpm.isDeviceOwnerApp(packageName),
                            ),
                        )
                    }
                    else -> result.notImplemented()
                }
            }
    }

    private fun enforceClientProtection(): Boolean {
        ManagerDeviceAdminReceiver.applyProtection(this)
        val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val admin = ManagerDeviceAdminReceiver.component(this)
        if (!dpm.isAdminActive(admin)) {
            try {
                val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                    putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin)
                    putExtra(
                        DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                        "PayPulse keeps this app uninstall-protected until your financing contract is paid in full.",
                    )
                }
                startActivity(intent)
            } catch (_: Exception) {
                return false
            }
        }
        return dpm.isAdminActive(admin) || dpm.isDeviceOwnerApp(packageName)
    }

    private fun openUrl(url: String): Boolean {
        if (url.isEmpty()) return false
        return try {
            val action = if (url.startsWith("tel:", ignoreCase = true)) {
                Intent.ACTION_DIAL
            } else {
                Intent.ACTION_VIEW
            }
            val intent = Intent(action, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun launchDocumentPicker(result: MethodChannel.Result) {
        if (pendingPickResult != null) {
            result.error("PICK_IN_PROGRESS", "A document selection is already open.", null)
            return
        }
        pendingPickResult = result
        try {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
                putExtra(
                    Intent.EXTRA_MIME_TYPES,
                    arrayOf("image/jpeg", "image/png", "image/webp", "image/*", "application/pdf"),
                )
            }
            @Suppress("DEPRECATION")
            startActivityForResult(
                Intent.createChooser(intent, "Select National ID Document"),
                REQ_PICK_ID_DOCUMENT,
            )
        } catch (e: Exception) {
            pendingPickResult = null
            result.error("PICK_LAUNCH_FAILED", e.message ?: "Unable to open file chooser", null)
        }
    }

    @Deprecated("Deprecated in Android Activity API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_PICK_ID_DOCUMENT) return

        val callback = pendingPickResult ?: return
        pendingPickResult = null

        val uri = data?.data
        if (resultCode != Activity.RESULT_OK || uri == null) {
            callback.success(null)
            return
        }

        thread {
            try {
                val payload = readPickedUri(uri)
                runOnUiThread { callback.success(payload) }
            } catch (e: Exception) {
                runOnUiThread {
                    callback.error("PICK_READ_FAILED", e.message ?: "Could not read selected file", null)
                }
            }
        }
    }

    private fun readPickedUri(uri: Uri): Map<String, Any> {
        var fileName = "national-id.jpg"
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    val name = cursor.getString(idx)
                    if (!name.isNullOrBlank()) fileName = name
                }
            }
        }

        var mimeType = (contentResolver.getType(uri) ?: "").trim().lowercase()
        if (mimeType.isEmpty()) {
            mimeType = inferMimeFromName(fileName)
        }

        val rawBytes = contentResolver.openInputStream(uri)?.use { input ->
            val buf = ByteArrayOutputStream()
            val tmp = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val n = input.read(tmp)
                if (n <= 0) break
                total += n
                if (total > MAX_RAW_READ_BYTES) {
                    throw IllegalArgumentException("Selected file is too large (max 20 MB).")
                }
                buf.write(tmp, 0, n)
            }
            buf.toByteArray()
        } ?: throw IllegalStateException("Could not open selected document")

        val isPdf = mimeType == "application/pdf" || fileName.lowercase().endsWith(".pdf")
        if (isPdf) {
            if (rawBytes.size > MAX_UPLOAD_BYTES) {
                throw IllegalArgumentException("PDF exceeds 5 MB upload limit.")
            }
            return mapOf(
                "fileName" to fileName,
                "contentType" to "application/pdf",
                "bytes" to rawBytes,
            )
        }

        // Normalize / optimize images when oversized or non-standard mobile format (e.g. HEIC)
        val isStandardWebImage = mimeType == "image/jpeg" || mimeType == "image/png" || mimeType == "image/webp"
        if (rawBytes.size <= OPTIMIZE_IMAGE_THRESHOLD_BYTES && isStandardWebImage) {
            return mapOf(
                "fileName" to fileName,
                "contentType" to mimeType,
                "bytes" to rawBytes,
            )
        }

        val decoded = decodeScaledBitmap(rawBytes)
        if (decoded != null) {
            try {
                var quality = 88
                var outBytes = compressJpeg(decoded, quality)
                while (outBytes.size > MAX_UPLOAD_BYTES && quality > 45) {
                    quality -= 12
                    outBytes = compressJpeg(decoded, quality)
                }
                val jpegName = replaceExtensionWithJpg(fileName)
                return mapOf(
                    "fileName" to jpegName,
                    "contentType" to "image/jpeg",
                    "bytes" to outBytes,
                )
            } finally {
                decoded.recycle()
            }
        }

        if (rawBytes.size > MAX_UPLOAD_BYTES) {
            throw IllegalArgumentException("Image exceeds 5 MB limit.")
        }
        return mapOf(
            "fileName" to fileName,
            "contentType" to mimeType,
            "bytes" to rawBytes,
        )
    }

    private fun decodeScaledBitmap(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        val maxSide = max(bounds.outWidth, bounds.outHeight)
        while (maxSide / sample > MAX_IMAGE_DIMENSION * 2) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        val curMax = max(bmp.width, bmp.height)
        if (curMax <= MAX_IMAGE_DIMENSION) return bmp

        val scale = MAX_IMAGE_DIMENSION.toFloat() / curMax.toFloat()
        val w = (bmp.width * scale).toInt().coerceAtLeast(1)
        val h = (bmp.height * scale).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(bmp, w, h, true)
        if (scaled !== bmp) bmp.recycle()
        return scaled
    }

    private fun compressJpeg(bitmap: Bitmap, quality: Int): ByteArray {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
        return out.toByteArray()
    }

    private fun inferMimeFromName(name: String): String {
        val lower = name.lowercase()
        return when {
            lower.endsWith(".png") -> "image/png"
            lower.endsWith(".webp") -> "image/webp"
            lower.endsWith(".pdf") -> "application/pdf"
            else -> "image/jpeg"
        }
    }

    private fun replaceExtensionWithJpg(name: String): String {
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        return "$stem.jpg"
    }
}
