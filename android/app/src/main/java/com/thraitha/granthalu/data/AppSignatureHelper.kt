package com.thraitha.granthalu.data

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.security.MessageDigest

object AppSignatureHelper {

    fun getSha1Bytes(context: Context): ByteArray? {
        return runCatching {
            val pm = context.packageManager
            val pkgName = context.packageName
            val certBytes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val info = pm.getPackageInfo(pkgName, PackageManager.GET_SIGNING_CERTIFICATES)
                val signInfo = info.signingInfo
                val sigs = if (signInfo?.hasMultipleSigners() == true) {
                    signInfo.apkContentsSigners
                } else {
                    signInfo?.signingCertificateHistory
                }
                sigs?.firstOrNull()?.toByteArray()
            } else {
                @Suppress("DEPRECATION")
                val info = pm.getPackageInfo(pkgName, PackageManager.GET_SIGNATURES)
                @Suppress("DEPRECATION")
                info.signatures?.firstOrNull()?.toByteArray()
            } ?: return@runCatching null

            MessageDigest.getInstance("SHA-1").digest(certBytes)
        }.getOrNull()
    }

    /** Lowercase hex SHA-1 without colons for Google X-Android-Cert header. */
    fun getSha1Header(context: Context): String {
        val digest = getSha1Bytes(context) ?: return ""
        return digest.joinToString("") { "%02x".format(it) }
    }

    /** Uppercase colon-separated SHA-1 for display in Google Cloud Console. */
    fun getSha1Display(context: Context): String {
        val digest = getSha1Bytes(context) ?: return "Unavailable"
        return digest.joinToString(":") { "%02X".format(it) }
    }
}
