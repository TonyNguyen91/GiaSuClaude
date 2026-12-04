package vn.tung.giasu

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max

/** Camera sau: hiện khung ngắm khi cần và chụp ảnh vở (JPEG đã thu nhỏ). */
class CameraHelper(private val ctx: Context, private val owner: LifecycleOwner) {

    private val preview = Preview.Builder().build()
    private var imageCapture: ImageCapture? = null
    private val worker = Executors.newSingleThreadExecutor()
    private var bound = false

    fun bind() {
        if (bound) return
        val future = ProcessCameraProvider.getInstance(ctx)
        future.addListener({
            val provider = future.get()
            val capture = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .setFlashMode(ImageCapture.FLASH_MODE_OFF)
                .build()
            provider.unbindAll()
            provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
            imageCapture = capture
            bound = true
        }, ContextCompat.getMainExecutor(ctx))
    }

    /** Gắn khung ngắm; truyền null khi ở chế độ màn hình đen để đỡ tốn pin. */
    fun attachPreview(view: PreviewView?) {
        preview.setSurfaceProvider(view?.surfaceProvider)
    }

    suspend fun captureJpeg(): ByteArray = suspendCancellableCoroutine { cont ->
        val capture = imageCapture
        if (capture == null) {
            cont.resumeWithException(IllegalStateException("Camera chưa sẵn sàng"))
            return@suspendCancellableCoroutine
        }
        capture.takePicture(worker, object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                try {
                    val bytes = toJpeg(image)
                    if (cont.isActive) cont.resume(bytes)
                } catch (e: Exception) {
                    if (cont.isActive) cont.resumeWithException(e)
                }
            }

            override fun onError(exception: ImageCaptureException) {
                if (cont.isActive) cont.resumeWithException(exception)
            }
        })
    }

    private fun toJpeg(image: ImageProxy): ByteArray {
        val rotation = image.imageInfo.rotationDegrees
        val src = image.use { it.toBitmap() }

        // Xoay đúng chiều và thu nhỏ cạnh dài về 1280 px (đủ đọc chữ, đỡ tốn tiền API)
        val scale = minOf(1f, 1280f / max(src.width, src.height))
        val m = Matrix().apply {
            postScale(scale, scale)
            postRotate(rotation.toFloat())
        }
        val out = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        return ByteArrayOutputStream().use { bos ->
            out.compress(Bitmap.CompressFormat.JPEG, 80, bos)
            bos.toByteArray()
        }
    }
}
