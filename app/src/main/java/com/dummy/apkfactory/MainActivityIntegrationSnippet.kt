package com.dummy.apkfactory

import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Drop-in Activity flow demonstrating:
 * 1. Asking for "Install unknown apps" permission on launch / before build.
 * 2. Patching the selected logo into the generated APK (stripping adaptive XML overrides).
 * 3. Automatically launching the Android package installer prompt right after APK creation.
 */
class MainActivityIntegrationExample : AppCompatActivity() {

    private var pendingApkToInstall: File? = null

    private val unknownSourcesLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            val apk = pendingApkToInstall
            if (apk != null && apk.exists() && InstallHelper.canInstallPackages(this)) {
                pendingApkToInstall = null
                InstallHelper.triggerApkInstall(this, apk, null)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Proactively prompt the user to enable "Install unknown apps" if not yet granted
        if (!InstallHelper.canInstallPackages(this)) {
            InstallHelper.requestUnknownSourcesPermission(this, unknownSourcesLauncher)
        }
    }

    /**
     * Call this when the user taps "Generate / Build Dummy APK".
     */
    fun generateAndInstallDummyApk(
        templateUnsignedApk: File,
        selectedLogo: Bitmap?,
        signApkBlock: (unsignedPatchedApk: File, finalSignedApk: File) -> Unit
    ) {
        lifecycleScope.launch {
            val finalSignedApk = withContext(Dispatchers.IO) {
                val apkDir = File(cacheDir, "apks").apply { mkdirs() }
                val patchedUnsigned = File(apkDir, "patched_unsigned.apk")
                val signedOutput = File(apkDir, "dummy_generated_${System.currentTimeMillis()}.apk")

                if (selectedLogo != null) {
                    ApkIconPatcher.applyLogoToUnsignedApk(
                        unsignedApk = templateUnsignedApk,
                        outputApk = patchedUnsigned,
                        logoBitmap = selectedLogo
                    )
                    signApkBlock(patchedUnsigned, signedOutput)
                } else {
                    signApkBlock(templateUnsignedApk, signedOutput)
                }

                signedOutput
            }

            // Automatically trigger the system installer dialog right after generation
            if (InstallHelper.canInstallPackages(this@MainActivityIntegrationExample)) {
                InstallHelper.triggerApkInstall(this@MainActivityIntegrationExample, finalSignedApk)
            } else {
                pendingApkToInstall = finalSignedApk
                InstallHelper.requestUnknownSourcesPermission(
                    this@MainActivityIntegrationExample,
                    unknownSourcesLauncher
                )
            }
        }
    }
}
