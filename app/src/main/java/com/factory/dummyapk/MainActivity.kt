package com.factory.dummyapk

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.factory.dummyapk.databinding.ActivityMainBinding
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var selectedLogoBitmap: Bitmap? = null

    private val pickImageLauncher =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
            if (uri != null) {
                contentResolver.openInputStream(uri)?.use { stream ->
                    val decoded = BitmapFactory.decodeStream(stream)
                    if (decoded != null) {
                        selectedLogoBitmap = Bitmap.createScaledBitmap(decoded, 192, 192, true)
                        binding.ivLogoPreview.setImageBitmap(selectedLogoBitmap)
                    }
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.switchRandomPackage.setOnCheckedChangeListener { _, isChecked ->
            binding.tilCustomPackage.visibility = if (isChecked) View.GONE else View.VISIBLE
        }

        binding.btnPickLogo.setOnClickListener {
            pickImageLauncher.launch("image/*")
        }

        binding.btnGenerate.setOnClickListener {
            val displayName = binding.etDisplayName.text?.toString()?.trim().orEmpty()
            if (displayName.isEmpty()) {
                Toast.makeText(this, "Enter a dummy display name", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            val useRandom = binding.switchRandomPackage.isChecked
            val basePackage = binding.etCustomPackage.text?.toString()?.trim().orEmpty()
            if (!useRandom && !isValidPackageName(basePackage)) {
                Toast.makeText(
                    this,
                    "Enter a valid package name (e.g. com.example.app)",
                    Toast.LENGTH_LONG
                ).show()
                return@setOnClickListener
            }

            val count = binding.etCount.text?.toString()?.toIntOrNull() ?: 1
            if (count !in 1..50) {
                Toast.makeText(this, "Choose between 1 and 50 APKs", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            generateApks(displayName, useRandom, basePackage, count)
        }
    }

    private fun generateApks(
        displayName: String,
        useRandom: Boolean,
        basePackage: String,
        count: Int
    ) {
        binding.btnGenerate.isEnabled = false
        binding.llOutputContainer.removeAllViews()
        binding.tvStatus.text = "Generating $count signed dummy APK(s)..."

        val logoToUse = selectedLogoBitmap ?: createDefaultLogo()

        lifecycleScope.launch {
            val generatedFiles = withContext(Dispatchers.IO) {
                val outDir = File(cacheDir, "generated_apks").apply {
                    if (exists()) deleteRecursively()
                    mkdirs()
                }
                val builder = DummyApkBuilder(this@MainActivity)
                val list = mutableListOf<Pair<String, File>>()

                for (i in 1..count) {
                    val pkgName = if (useRandom) {
                        generateRandomComPackage()
                    } else if (count == 1) {
                        basePackage
                    } else {
                        "${basePackage}_$i"
                    }
                    val safeName = displayName.replace(Regex("[^a-zA-Z0-9_-]"), "_")
                    val outFile = File(outDir, "${safeName}_${i}_${pkgName}.apk")
                    builder.buildSignedDummyApk(
                        appName = displayName,
                        packageName = pkgName,
                        logoBitmap = logoToUse,
                        outputApk = outFile
                    )
                    list.add(pkgName to outFile)
                }
                list
            }

            binding.btnGenerate.isEnabled = true
            binding.tvStatus.text = "Done! Tap any APK below to install or share:"

            for ((pkgName, file) in generatedFiles) {
                addApkActionRow(pkgName, file)
            }
        }
    }

    private fun addApkActionRow(packageName: String, apkFile: File) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 8, 0, 8)
        }

        val installBtn = MaterialButton(this).apply {
            text = "Install ($packageName)"
            layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            )
            setOnClickListener { installApk(apkFile) }
        }

        val shareBtn = MaterialButton(
            this,
            null,
            com.google.android.material.R.attr.materialButtonOutlinedStyle
        ).apply {
            text = "Share"
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = 12
            }
            setOnClickListener { shareApk(apkFile) }
        }

        row.addView(installBtn)
        row.addView(shareBtn)
        binding.llOutputContainer.addView(row)
    }

    private fun installApk(apkFile: File) {
        val uri = FileProvider.getUriForFile(
            this,
            "$packageName.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivity(intent)
    }

    private fun shareApk(apkFile: File) {
        val uri = FileProvider.getUriForFile(
            this,
            "$packageName.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/vnd.android.package-archive"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, "Export Dummy APK"))
    }

    private fun generateRandomComPackage(): String {
        val words = listOf(
            "alpha", "beta", "nova", "pulse", "orbit", "pixel", "cloud",
            "spark", "zenith", "echo", "flux", "nexus", "drift", "prism"
        )
        val w1 = words.random()
        val w2 = words.random()
        val suffix = UUID.randomUUID().toString().replace("-", "").take(6)
        return "com.$w1.$w2$suffix"
    }

    private fun isValidPackageName(pkg: String): Boolean {
        return Regex("^[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z][a-zA-Z0-9_]*)+$").matches(pkg)
    }

    private fun createDefaultLogo(): Bitmap {
        val bmp = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.parseColor("#3F51B5"))
        return bmp
    }
}
