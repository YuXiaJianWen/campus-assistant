package com.campus.assistant.ui.scan

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.campus.assistant.R
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage

/**
 * 通用扫码页：使用 CameraX + ML Kit 识别二维码/条码，返回原始字符串。
 * 结果通过 Intent extra [EXTRA_RESULT] 返回给调用方，由业务层解析设备序列号。
 * 相机不可用或二维码污损时，可手动输入设备码。
 */
class ScanActivity : ComponentActivity() {

    @Volatile
    private var handled = false

    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startCamera() else {
            Toast.makeText(this, "需要相机权限才能扫码", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawable(ColorDrawable(Color.BLACK))
        setContentView(R.layout.activity_scan)

        findViewById<ImageButton>(R.id.btn_close).setOnClickListener { finish() }
        findViewById<Button>(R.id.btn_manual).setOnClickListener { showManualInputDialog() }
        findViewById<TextView>(R.id.scan_hint).text = "将趣智校园设备上的二维码放入取景框"

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startCamera()
        } else {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun startCamera() {
        val previewView = findViewById<PreviewView>(R.id.preview_view)
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            runCatching {
                val provider = future.get()
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(ContextCompat.getMainExecutor(this), BarcodeAnalyzer { raw -> deliver(raw) })
                provider.unbindAll()
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            }.onFailure {
                Toast.makeText(this, "相机启动失败，可点击下方按钮手动输入设备码", Toast.LENGTH_SHORT).show()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun deliver(raw: String) {
        if (handled) return
        handled = true
        setResult(RESULT_OK, Intent().putExtra(EXTRA_RESULT, raw))
        finish()
    }

    private fun showManualInputDialog() {
        val input = EditText(this).apply {
            hint = "设备二维码原始内容或设备码"
            isSingleLine = true
        }
        val container = android.widget.FrameLayout(this).apply {
            val pad = (20 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad / 2, pad, 0)
            addView(input, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("手动输入设备码")
            .setView(container)
            .setPositiveButton("确定") { _, _ ->
                val text = input.text?.toString()?.trim().orEmpty()
                if (text.isNotEmpty()) deliver(text)
            }
            .setNegativeButton("取消", null)
            .show()
    }

    @OptIn(ExperimentalGetImage::class)
    @SuppressLint("UnsafeOptInUsageError")
    private class BarcodeAnalyzer(private val onFound: (String) -> Unit) : ImageAnalysis.Analyzer {
        private val options = BarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_ALL_FORMATS)
            .build()
        private val scanner = BarcodeScanning.getClient(options)

        override fun analyze(image: ImageProxy) {
            val mediaImage = image.image
            if (mediaImage == null) {
                image.close()
                return
            }
            val input = InputImage.fromMediaImage(mediaImage, image.imageInfo.rotationDegrees)
            scanner.process(input)
                .addOnSuccessListener { barcodes ->
                    val raw = barcodes.firstNotNullOfOrNull { b -> b.rawValue?.takeIf { it.isNotBlank() } }
                    if (raw != null) onFound(raw)
                }
                .addOnCompleteListener { image.close() }
        }
    }

    companion object {
        const val EXTRA_RESULT = "scan_result"
    }
}
