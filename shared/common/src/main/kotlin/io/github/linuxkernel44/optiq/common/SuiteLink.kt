package io.github.linuxkernel44.optiq.common

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri

/** How the two apps find each other. */
object SuiteLink {
    const val EDITOR_PACKAGE = "io.github.linuxkernel44.optiqeditor"
    const val CAMERA_PACKAGE = "io.github.linuxkernel44.optiqcamera"
    const val ACTION_LIBRARY = "io.github.linuxkernel44.optiq.LIBRARY"
    const val ACTION_MODELS = "io.github.linuxkernel44.optiq.MODELS"

    fun editIntent(uri: Uri, mimeType: String): Intent =
        Intent(Intent.ACTION_EDIT)
            .setPackage(EDITOR_PACKAGE)
            .setDataAndType(uri, mimeType)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .apply { clipData = ClipData.newRawUri(null, uri) }

    /** Returns false when OptiqEditor is not installed. */
    fun openInEditor(context: Context, uri: Uri, mimeType: String): Boolean = try {
        context.startActivity(editIntent(uri, mimeType))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }

    /** Returns false when OptiqEditor is not installed or has no library yet. */
    fun openLibrary(context: Context): Boolean = try {
        context.startActivity(Intent(ACTION_LIBRARY).setPackage(EDITOR_PACKAGE))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }

    /** Opens the screen where AI models are added. Returns false when OptiqEditor cannot show it. */
    fun openModels(context: Context): Boolean = try {
        context.startActivity(Intent(ACTION_MODELS).setPackage(EDITOR_PACKAGE))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }

    fun openCamera(context: Context): Boolean {
        val launch = context.packageManager.getLaunchIntentForPackage(CAMERA_PACKAGE) ?: return false
        context.startActivity(launch)
        return true
    }
}
