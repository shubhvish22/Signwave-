package com.example.security

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Debug
import java.io.File
import java.security.MessageDigest

enum class SecurityRiskLevel {
    CLEAN,
    ELEVATED,
    COMPROMISED
}

data class SecurityAuditReport(
    val isDebuggerAttached: Boolean,
    val isDebuggableBuild: Boolean,
    val hasTracerPid: Boolean,
    val hasRootOrTestKeys: Boolean,
    val hasInstrumentationIndicators: Boolean,
    val signingCertSha256: String,
    val riskLevel: SecurityRiskLevel
)

interface SecurityEnvironmentProbe {
    fun isDebuggerConnected(): Boolean
    fun isDebuggableBuild(): Boolean
    fun readTracerPid(): Int
    fun hasTestKeysOrRootBinary(): Boolean
    fun hasInstrumentationArtifacts(): Boolean
    fun readSigningCertSha256(): String
}

class AndroidSecurityEnvironmentProbe(
    private val context: Context
) : SecurityEnvironmentProbe {

    override fun isDebuggerConnected(): Boolean =
        runCatching { Debug.isDebuggerConnected() || Debug.waitingForDebugger() }.getOrDefault(false)

    override fun isDebuggableBuild(): Boolean =
        runCatching {
            (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        }.getOrDefault(false)

    override fun readTracerPid(): Int = runCatching {
        val statusFile = File("/proc/self/status")
        if (!statusFile.canRead()) return@runCatching 0
        statusFile.useLines { lines ->
            lines.firstOrNull { it.startsWith("TracerPid:") }
                ?.substringAfter("TracerPid:")
                ?.trim()
                ?.toIntOrNull()
                ?: 0
        }
    }.getOrDefault(0)

    override fun hasTestKeysOrRootBinary(): Boolean {
        val hasTestKeys = Build.TAGS?.contains("test-keys", ignoreCase = true) == true
        if (hasTestKeys) return true
        return SU_BINARY_PATHS.any { path -> runCatching { File(path).exists() }.getOrDefault(false) }
    }

    override fun hasInstrumentationArtifacts(): Boolean = runCatching {
        val mapsFile = File("/proc/self/maps")
        if (!mapsFile.canRead()) return@runCatching false
        mapsFile.useLines { lines ->
            lines.any { line ->
                val lower = line.lowercase()
                lower.contains("frida") || lower.contains("xposed") || lower.contains("substrate")
            }
        }
    }.getOrDefault(false)

    @Suppress("DEPRECATION")
    override fun readSigningCertSha256(): String = runCatching {
        val pm = context.packageManager
        val pkg = context.packageName
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES)
            info.signingInfo?.apkContentsSigners
        } else {
            pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES).signatures
        }
        val firstCert = signatures?.firstOrNull()?.toByteArray() ?: return@runCatching UNAVAILABLE_DIGEST
        SecurityIntegrityGuard.sha256Hex(firstCert)
    }.getOrDefault(UNAVAILABLE_DIGEST)

    companion object {
        private const val UNAVAILABLE_DIGEST = "unavailable"
        private val SU_BINARY_PATHS = arrayOf(
            "/system/bin/su",
            "/system/xbin/su",
            "/sbin/su",
            "/system/app/Superuser.apk",
            "/data/local/xbin/su",
            "/data/local/bin/su"
        )
    }
}

/**
 * Runtime integrity and tamper-awareness helper for offline red-team audits.
 * Surfaces non-fatal security telemetry so release builds can degrade gracefully
 * or refuse tampered assets without breaking legitimate accessibility use.
 */
object SecurityIntegrityGuard {

    fun evaluateRuntime(
        probe: SecurityEnvironmentProbe,
        expectedSigningSha256: String? = null
    ): SecurityAuditReport {
        val debugger = probe.isDebuggerConnected()
        val debuggable = probe.isDebuggableBuild()
        val tracerPid = probe.readTracerPid() > 0
        val rootOrTestKeys = probe.hasTestKeysOrRootBinary()
        val instrumentation = probe.hasInstrumentationArtifacts()
        val certSha = probe.readSigningCertSha256()

        val certMismatch = !expectedSigningSha256.isNullOrBlank() &&
            !certSha.equals(expectedSigningSha256, ignoreCase = true)

        val risk = when {
            instrumentation || tracerPid || certMismatch -> SecurityRiskLevel.COMPROMISED
            debugger || debuggable || rootOrTestKeys -> SecurityRiskLevel.ELEVATED
            else -> SecurityRiskLevel.CLEAN
        }

        return SecurityAuditReport(
            isDebuggerAttached = debugger,
            isDebuggableBuild = debuggable,
            hasTracerPid = tracerPid,
            hasRootOrTestKeys = rootOrTestKeys,
            hasInstrumentationIndicators = instrumentation,
            signingCertSha256 = certSha,
            riskLevel = risk
        )
    }

    fun evaluateContext(
        context: Context,
        expectedSigningSha256: String? = null
    ): SecurityAuditReport = evaluateRuntime(
        probe = AndroidSecurityEnvironmentProbe(context.applicationContext),
        expectedSigningSha256 = expectedSigningSha256
    )

    fun verifyAssetDigest(
        context: Context,
        assetName: String,
        expectedSha256: String
    ): Boolean = runCatching {
        val bytes = context.assets.open(assetName).use { it.readBytes() }
        sha256Hex(bytes).equals(expectedSha256.trim(), ignoreCase = true)
    }.getOrDefault(false)

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val hexChars = CharArray(digest.size * 2)
        val alphabet = "0123456789abcdef"
        for (i in digest.indices) {
            val v = digest[i].toInt() and 0xFF
            hexChars[i * 2] = alphabet[v ushr 4]
            hexChars[i * 2 + 1] = alphabet[v and 0x0F]
        }
        return String(hexChars)
    }
}
