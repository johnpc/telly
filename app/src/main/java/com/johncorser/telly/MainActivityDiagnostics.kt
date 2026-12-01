package com.johncorser.telly

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import com.johncorser.telly.core.ServiceLocator
import com.johncorser.telly.features.diagnostics.DiagnosticsEnvironment
import com.johncorser.telly.features.player.PlaybackSessionLog
import com.johncorser.telly.features.playlist.PlaylistLoader
import com.johncorser.telly.features.settings.SettingsDiagnostics

// The per-playlist Diagnostics rows' platform side: app/device identity,
// the probe seam, the last playback session and the clipboard/share exit.
// Logic lives in features/diagnostics (pure, unit-tested).

internal fun MainActivity.settingsDiagnostics(loader: PlaylistLoader): SettingsDiagnostics =
    SettingsDiagnostics(
        environment = diagnosticsEnvironment(),
        loadPlaylist = loader::load,
        playbackSession = { PlaybackSessionLog.shared.last.value },
        clock = ServiceLocator.clock,
    )

private fun MainActivity.diagnosticsEnvironment(): DiagnosticsEnvironment {
    val info = runCatching { packageManager.getPackageInfo(packageName, 0) }.getOrNull()
    return DiagnosticsEnvironment(
        appVersionName = info?.versionName ?: "unknown",
        appVersionCode = info?.let { PackageInfoCompat.getLongVersionCode(it) } ?: 0,
        androidVersion = "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
        deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}",
    )
}

/**
 * "Copy diagnostics report": the clipboard AND an ACTION_SEND chooser. Many
 * Android TV builds ship no clipboard consumer and no share target at all,
 * so both are best-effort — the report is always readable on screen too.
 */
internal fun Context.shareDiagnostics(report: String) {
    runCatching {
        val clipboard = getSystemService(android.content.ClipboardManager::class.java)
        clipboard?.setPrimaryClip(android.content.ClipData.newPlainText(DIAGNOSTICS_LABEL, report))
    }
    runCatching {
        val send =
            Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, DIAGNOSTICS_LABEL)
                .putExtra(Intent.EXTRA_TEXT, report)
        if (hasRealShareTarget(send)) {
            startActivity(Intent.createChooser(send, DIAGNOSTICS_LABEL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}

/**
 * True only when something can really receive the text. Android TV ships
 * `com.android.tv.frameworkpackagestubs`, which REGISTERS for ACTION_SEND
 * and answers it with the system toast "This action isn't supported" — so a
 * plain resolveActivity check still fires a chooser that cannot share
 * (observed on the API 36 TV emulator). The report stays on screen either way.
 */
private fun Context.hasRealShareTarget(send: Intent): Boolean =
    packageManager
        .queryIntentActivities(send, 0)
        .any { !it.activityInfo.packageName.endsWith(FRAMEWORK_STUBS_SUFFIX) }

private const val FRAMEWORK_STUBS_SUFFIX = "frameworkpackagestubs"

private const val DIAGNOSTICS_LABEL = "telly playlist diagnostics"
