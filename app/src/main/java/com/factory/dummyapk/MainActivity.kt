package com.factory.dummyapk

import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.security.SecureRandom

class MainActivity : AppCompatActivity() {

    private lateinit var etDisplayName: TextInputEditText
    private lateinit var ivLogoPreview: ImageView
    private lateinit var tvLogoStatus: TextView
    private lateinit var btnPickLogo: MaterialButton
    private lateinit var switchRandomCom: MaterialSwitch
    private lateinit var tilBasePackage: TextInputLayout
    private lateinit var etBasePackage: TextInputEditText
    private lateinit var etCount: TextInputEditText
    private lateinit var btnGenerate: MaterialButton
    private lateinit var progressBar: ProgressBar
    private lateinit var tvStatus: TextView
    private lateinit var llOutputList: LinearLayout

    private var selectedLogoBitmap: Bitmap? = null
    private val rng = SecureRandom()

    private val adjectives = listOf(
        "swift", "nova", "amber", "cobalt", "crimson", "velvet", "solar", "lunar",
        "arctic", "cedar", "maple", "vivid", "prism", "echo", "orbit", "pixel",
        "spark", "breeze", "summit", "canyon", "harbor", "meadow", "quartz", "onyx",
        "silver", "golden", "indigo", "coral", "zephyr", "zenith", "atlas", "beacon"
    )

    private val nouns = listOf(
        "fox", "owl", "wolf", "hawk", "lynx", "bear", "raven", "otter",
        "wave", "peak", "cloud", "stone", "flame", "brook", "forge", "vault",
        "pulse", "node", "grid", "link", "core", "cube", "star", "moon",
        "leaf", "pine", "oak", "river", "trail", "crest", "drift", "tide"
    )

    private val pickLogoLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                contentResolver.openInputStream(uri)?.use { stream ->
                    val decoded = BitmapFactory.decodeStream(stream)
                    if (decoded != null) {
                        selectedLogoBitmap = decoded
                        ivLogoPreview.setImageBitmap(decoded)
                        tvLogoStatus.text = "Custom logo selected"
                    } else {
                        Toast.makeText(this, "Could not decode image", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                Toast.makeText(this, "Error loading logo: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        etDisplayName = findViewById(R.id.etDisplayName)
        ivLogoPreview = findViewById(R.id.ivLogoPreview)
        tvLogoStatus = findViewById(R.id.tvLogoStatus)
        btnPickLogo = findViewById(R.id.btnPickLogo)
        switchRandomCom = findViewById(R.id.switchRandomCom)
        tilBasePackage = findViewById(R.id.tilBasePackage)
        etBasePackage = findViewById(R.id.etBasePackage)
        etCount = findViewById(R.id.etCount)
        btnGenerate = findViewById(R.id.btnGenerate)
        progressBar = findViewById(R.id.progressBar)
        tvStatus = findViewById(R.id.tvStatus)
        llOutputList = findViewById(R.id.llOutputList)

        btnPickLogo.setOnClickListener {
            pickLogoLauncher.launch("image/*")
        }

        switchRandomCom.setOnCheckedChangeListener { _, isChecked ->
            tilBasePackage.visibility = if (isChecked) View.GONE else View.VISIBLE
        }

        btnGenerate.setOnClickListener {
            startGeneration()
        }
    }

    private fun generateRandomPackageName(used: MutableSet<String>): String {
        while (true) {
            val a = adjectives[rng.nextInt(adjectives.size)]
            val b = nouns[rng.nextInt(nouns.size)]
            val suffix = 100 + rng.nextInt(900)
            val candidate = "com.$a.$b$suffix"
            if (used.add(candidate)) return candidate
        }
    }

    private fun sanitizePackage(raw: String): String {
        val cleaned = raw.trim().lowercase().replace(Regex("[^a-z0-9.]"), "")
        val parts = cleaned.split(".").filter { it.isNotEmpty() }.map { part ->
            if (part[0].isDigit()) "a$part" else part
        }
        return when {
            parts.size >= 2 -> parts.joinToString(".")
            parts.size == 1 -> "com.${parts[0]}.app"
            else -> "com.custom.dummyapp"
        }
    }

    private fun startGeneration() {
        val displayName = etDisplayName.text?.toString()?.trim().orEmpty()
        if (displayName.isEmpty()) {
            etDisplayName.error = "Enter a dummy display name"
            return
        }

        val count = etCount.text?.toString()?.trim()?.toIntOrNull() ?: 0
        if (count !in 1..50) {
            etCount.error = "Enter a number between 1 and 50"
            return
        }

        val useRandomCom = switchRandomCom.isChecked
        val basePkg = sanitizePackage(etBasePackage.text?.toString().orEmpty())

        btnGenerate.isEnabled = false
        progressBar.visibility = View.VISIBLE
        progressBar.max = count
        progressBar.progress = 0
        llOutputList.removeAllViews()
        tvStatus.text = "Preparing APK builder..."

        val outDir = File(cacheDir, "generated_apks").apply {
            if (exists()) deleteRecursively()
            mkdirs()
        }

        val usedPackages = mutableSetOf<String>()
        val logoToUse = selectedLogoBitmap ?: BitmapFactory.decodeResource(resources, R.mipmap.ic_launcher)

        lifecycleScope.launch {
            val results = mutableListOf<GeneratedApkResult>()
            try {
                withContext(Dispatchers.IO) {
                    val builder = DummyApkBuilder(this@MainActivity)
                    for (i in 1..count) {
                        val pkgName = if (useRandomCom) {
                            generateRandomPackageName(usedPackages)
                        } else {
                            if (count == 1) basePkg else "${basePkg}.app$i"
                        }

                        val safeTitle = displayName.replace(Regex("[^A-Za-z0-9_-]"), "_").take(24)
                        val fileName = "${safeTitle}_${i}_${pkgName.substringAfterLast('.')}.apk"
                        val outFile = File(outDir, fileName)

                        builder.buildSignedDummyApk(
                            displayName = displayName,
                            packageName = pkgName,
                            logoBitmap = logoToUse,
                            outputFile = outFile
                        )

                        saveToDownloads(outFile, fileName)
                        results.add(GeneratedApkResult(fileName, pkgName, outFile))

                        withContext(Dispatchers.Main) {
                            progressBar.progress = i
                            tvStatus.text = "Built $i / $count APKs..."
                        }
                    }
                }

                tvStatus.text = "Done! Saved $count APK(s) to your Downloads/DummyApks folder."
                results.forEach { addResultCard(it) }
            } catch (e: Exception) {
                tvStatus.text = "Build failed: ${e.message}"
                Toast.makeText(this@MainActivity, "Error: ${e.message}", Toast.LENGTH_LONG).show()
            } finally {
                btnGenerate.isEnabled = true
            }
        }
    }

    private fun saveToDownloads(sourceFile: File, fileName: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "application/vnd.android.package-archive")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/DummyApks")
            }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                contentResolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(sourceFile).use { input ->
                        input.copyTo(out)
                    }
                }
            }
        } else {
            val dlDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "DummyApks"
            ).apply { mkdirs() }
            sourceFile.copyTo(File(dlDir, fileName), overwrite = true)
        }
    }

    private fun addResultCard(item: GeneratedApkResult) {
        val card = LayoutInflater.from(this).inflate(R.layout.item_generated_apk, llOutputList, false)
        card.findViewById<TextView>(R.id.tvItemFileName).text = item.fileName
        card.findViewById<TextView>(R.id.tvItemPackage).text = item.packageName

        card.findViewById<MaterialButton>(R.id.btnInstall).setOnClickListener {
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", item.file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(intent)
        }

        card.findViewById<MaterialButton>(R.id.btnShare).setOnClickListener {
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", item.file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/vnd.android.package-archive"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "Share ${item.fileName}"))
        }

        llOutputList.addView(card)
    }

    data class GeneratedApkResult(
        val fileName: String,
        val packageName: String,
        val file: File
    )
}
