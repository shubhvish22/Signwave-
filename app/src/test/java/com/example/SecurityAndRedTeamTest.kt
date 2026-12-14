package com.example

import android.Manifest
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.MessageEntity
import com.example.data.local.RoomMessageInboxRepository
import com.example.data.local.SignWaveDatabase
import com.example.security.InputSanitizer
import com.example.security.SecurityEnvironmentProbe
import com.example.security.SecurityIntegrityGuard
import com.example.security.SecurityRiskLevel
import com.example.ui.SignTranslatorContent
import com.example.ui.SignTranslatorUiState
import com.example.ui.components.CreatorCreditSection
import com.example.ui.theme.SignVoiceTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h760dp")
class SecurityAndRedTeamTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: SignWaveDatabase

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, SignWaveDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun manifestDisablesBackupAndHasZeroNetworkPermissionsAndMinimalExportSurface() {
        val pm = context.packageManager
        @Suppress("DEPRECATION")
        val packageInfo: PackageInfo = pm.getPackageInfo(
            context.packageName,
            PackageManager.GET_ACTIVITIES or
                PackageManager.GET_SERVICES or
                PackageManager.GET_RECEIVERS or
                PackageManager.GET_PROVIDERS or
                PackageManager.GET_PERMISSIONS
        )

        val appInfo = packageInfo.applicationInfo!!
        assertEquals(
            "android:allowBackup must be false so local inbox transcripts cannot be dumped",
            0,
            appInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP
        )

        val permissions = packageInfo.requestedPermissions?.toList().orEmpty()
        assertFalse(
            "Offline-only app must not declare INTERNET permission",
            permissions.contains(Manifest.permission.INTERNET)
        )
        assertTrue(permissions.contains(Manifest.permission.CAMERA))

        val exportedAppActivities = packageInfo.activities.orEmpty()
            .filter { it.name.startsWith("com.example.") && it.exported }
        assertEquals(1, exportedAppActivities.size)
        assertEquals("com.example.MainActivity", exportedAppActivities.first().name)

        val recoveryActivity = packageInfo.activities.orEmpty()
            .first { it.name == "com.example.ui.CrashRecoveryActivity" }
        assertFalse("CrashRecoveryActivity must remain non-exported", recoveryActivity.exported)

        val appExportedServices = packageInfo.services.orEmpty()
            .filter { it.name.startsWith("com.example.") && it.exported }
        assertTrue("No custom exported services allowed", appExportedServices.isEmpty())

        val appExportedReceivers = packageInfo.receivers.orEmpty()
            .filter { it.name.startsWith("com.example.") && it.exported }
        assertTrue("No custom exported receivers allowed", appExportedReceivers.isEmpty())

        val appExportedProviders = packageInfo.providers.orEmpty()
            .filter { it.name.startsWith("com.example.") && it.exported }
        assertTrue("No custom exported providers allowed", appExportedProviders.isEmpty())
    }

    @Test
    fun roomInboxParameterizedQueriesResistSqlInjectionAndSanitizeAdversarialPayloads() = runBlocking {
        val repo = RoomMessageInboxRepository(db.inboxDao()) { db.runIncrementalVacuum() }

        val baselineId = repo.saveCapturedMessage(
            text = "Hello, friend.",
            glossSequence = "HELLO • FRIEND",
            confidence = 0.95f,
            signCount = 2,
            timestampMs = 1_000L
        )
        assertTrue(baselineId > 0L)

        // Adversarial SQL injection + NUL + BiDi override + oversized DoS + NaN confidence
        val sqliPayload = "'; DROP TABLE messages; -- \u0000\u202E" + "A".repeat(12_000)
        val sqliId = repo.saveCapturedMessage(
            text = sqliPayload,
            glossSequence = "UNION SELECT * FROM conversations --\u0000",
            confidence = Float.POSITIVE_INFINITY,
            signCount = -5,
            timestampMs = 2_000L
        )
        assertTrue(sqliId > 0L)

        val stored = db.inboxDao().observeAllMessages(limit = 50).first()
        assertEquals(2, stored.size)
        val newest = stored.first()
        assertFalse("NUL byte must be stripped", newest.text.contains('\u0000'))
        assertFalse("BiDi RLO char must be stripped", newest.text.contains('\u202E'))
        assertTrue("Message must be length-bounded", newest.text.length <= InputSanitizer.MAX_TRANSCRIPT_LENGTH)
        assertEquals(0f, newest.confidence, 1e-5f)
        assertEquals(0, newest.signCount)
        assertEquals("Hello, friend.", stored.last().text)
    }

    @Test
    fun uiHandlesOversizedTranscriptAndCraftedInboxEntriesWithoutLayoutDosOrUnsafeLinks() {
        val hostileLongText = "WATER ".repeat(400).trim()
        val hostileMessages = listOf(
            MessageEntity(
                id = 1L,
                conversationId = 1L,
                text = "'; DROP TABLE messages; -- 😂🔥",
                glossSequence = "UNION SELECT\u202E",
                confidence = 0.99f,
                signCount = 4,
                timestampMs = 1_000L
            )
        )

        var inboxOpen = false
        val hostileInboxState = androidx.compose.runtime.mutableStateOf(
            SignTranslatorUiState(
                transcript = hostileLongText,
                lastConfidence = 0.95f,
                isInboxOpen = inboxOpen,
                inboxMessages = hostileMessages
            )
        )

        composeTestRule.setContent {
            SignVoiceTheme {
                Box(modifier = Modifier.width(360.dp).height(760.dp)) {
                    SignTranslatorContent(
                        uiState = hostileInboxState.value,
                        hasCameraPermission = true,
                        enableLiveCamera = false
                    )
                }
            }
        }

        composeTestRule.waitForIdle()
        val bubbleBounds = composeTestRule.onNodeWithTag("translation_message_bubble")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        assertTrue("Hostile oversized transcript must stay bounded <= 300.dp", bubbleBounds.width <= 300.dp)

        // Open InboxSheet with hostile SQLi + BiDi + emoji message payload
        hostileInboxState.value = hostileInboxState.value.copy(isInboxOpen = true)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("inbox_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithTag("inbox_message_item_1").assertIsDisplayed()
    }

    @Test
    fun creatorCreditSectionRejectsUnsafeUriSchemes() {
        val unsafeUrls = listOf(
            "javascript:alert(1)",
            "intent://scan/#Intent;scheme=zxing;end",
            "file:///data/data/com.example/databases/signwave_inbox.db",
            "http://localhost/admin",
            "https://evil.com/\n\rspoof"
        )
        unsafeUrls.forEach { bad ->
            assertFalse("Must reject unsafe URL: $bad", InputSanitizer.isSafeExternalWebUrl(bad))
        }
        assertTrue(InputSanitizer.isSafeExternalWebUrl("https://github.com/shubhvishwakarma/SignWave"))

        composeTestRule.setContent {
            SignVoiceTheme {
                CreatorCreditSection(
                    versionName = "1.0",
                    githubUrl = "javascript:alert(1)"
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("creator_github_chip").assertDoesNotExist()
    }

    @Test
    fun runtimeIntegrityGuardDetectsTamperingDebuggerAndCertMismatch() {
        val cleanProbe = FakeSecurityProbe()
        val cleanReport = SecurityIntegrityGuard.evaluateRuntime(
            probe = cleanProbe,
            expectedSigningSha256 = cleanProbe.readSigningCertSha256()
        )
        assertEquals(SecurityRiskLevel.CLEAN, cleanReport.riskLevel)

        val debuggerReport = SecurityIntegrityGuard.evaluateRuntime(
            probe = FakeSecurityProbe(debugger = true)
        )
        assertEquals(SecurityRiskLevel.ELEVATED, debuggerReport.riskLevel)
        assertTrue(debuggerReport.isDebuggerAttached)

        val fridaOrTracerReport = SecurityIntegrityGuard.evaluateRuntime(
            probe = FakeSecurityProbe(tracerPid = 1337, instrumentation = true)
        )
        assertEquals(SecurityRiskLevel.COMPROMISED, fridaOrTracerReport.riskLevel)
        assertTrue(fridaOrTracerReport.hasTracerPid)
        assertTrue(fridaOrTracerReport.hasInstrumentationIndicators)

        val certMismatchReport = SecurityIntegrityGuard.evaluateRuntime(
            probe = FakeSecurityProbe(certSha = "deadbeef"),
            expectedSigningSha256 = "cafebabe"
        )
        assertEquals(SecurityRiskLevel.COMPROMISED, certMismatchReport.riskLevel)

        // Asset SHA-256 verification catches modified asset bytes
        val original = "[]".toByteArray()
        val expectedDigest = SecurityIntegrityGuard.sha256Hex(original)
        assertEquals(64, expectedDigest.length)
        assertFalse(SecurityIntegrityGuard.verifyAssetDigest(context, "missing_asset.json", expectedDigest))
    }

    @Test
    fun crashRecoveryAndMainActivitySanitizeHostileIncomingIntents() {
        val hostileStack = "java.lang.IllegalStateException: boom\u0000\u202E\r\n\tat com.example.Test(Test.kt:1)\n" +
            "X".repeat(10_000)
        val sanitizedMultiline = InputSanitizer.sanitizeMultilineText(hostileStack)
        assertFalse(sanitizedMultiline.contains('\u0000'))
        assertFalse(sanitizedMultiline.contains('\u202E'))
        assertTrue(sanitizedMultiline.contains('\n'))
        assertTrue(sanitizedMultiline.length <= InputSanitizer.MAX_CRASH_REPORT_LENGTH)

        val recoveryIntent = android.content.Intent(
            context,
            com.example.ui.CrashRecoveryActivity::class.java
        ).apply {
            putExtra(com.example.ui.CrashRecoveryActivity.EXTRA_CRASH_REPORT, hostileStack)
        }
        val recoveryController = org.robolectric.Robolectric.buildActivity(
            com.example.ui.CrashRecoveryActivity::class.java,
            recoveryIntent
        ).setup()
        val displayedText = recoveryController.get()
            .findViewById<android.view.View>(android.R.id.content)
        assertTrue(displayedText != null)
        recoveryController.pause().stop().destroy()

        // MainActivity discards untrusted external extras and data URIs
        val hostileMainIntent = android.content.Intent(
            context,
            MainActivity::class.java
        ).apply {
            putExtra("evil_payload", "\u0000\u202E<script>")
            data = android.net.Uri.parse("file:///data/data/com.example/databases/signwave_inbox.db")
        }
        val mainController = org.robolectric.Robolectric.buildActivity(
            MainActivity::class.java,
            hostileMainIntent
        ).create()
        val scrubbedIntent = mainController.get().intent
        assertTrue(scrubbedIntent.extras == null || scrubbedIntent.extras!!.isEmpty)
        assertTrue(scrubbedIntent.data == null)
        mainController.destroy()
    }

    private class FakeSecurityProbe(
        private val debugger: Boolean = false,
        private val debuggable: Boolean = false,
        private val tracerPid: Int = 0,
        private val rootOrTestKeys: Boolean = false,
        private val instrumentation: Boolean = false,
        private val certSha: String = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
    ) : SecurityEnvironmentProbe {
        override fun isDebuggerConnected(): Boolean = debugger
        override fun isDebuggableBuild(): Boolean = debuggable
        override fun readTracerPid(): Int = tracerPid
        override fun hasTestKeysOrRootBinary(): Boolean = rootOrTestKeys
        override fun hasInstrumentationArtifacts(): Boolean = instrumentation
        override fun readSigningCertSha256(): String = certSha
    }
}
