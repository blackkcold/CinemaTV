package dev.cinematv

import android.os.ParcelFileDescriptor
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** Opt-in full-display screenshots from actual native windows, never composited. */
internal object PilotV2Evidence {
    /** Shell screencap is needed on the headless host-GPU TV AVD, where takeScreenshot returns null. */
    fun capturePng(file: File) {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val descriptor = automation.executeShellCommand("screencap -p")
        ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { input ->
            file.outputStream().use { output -> input.copyTo(output) }
        }
        check(file.length() > 8 && file.inputStream().use { it.read() } == 0x89) { "Invalid screencap PNG" }
    }
    fun capture(activity: ComponentActivity, stage: String, rule: ComposeTestRule) {
        val inst = InstrumentationRegistry.getInstrumentation()
        val args = InstrumentationRegistry.getArguments()
        if (args.getString("pilotEvidence") != "true") return
        val run = args.getString("runId") ?: error("Missing runId")
        require(run.matches(Regex("[A-Za-z0-9_-]{1,80}")) && stage.matches(Regex("[A-Za-z0-9_-]+")))
        require(args.getString("sourceSha")?.matches(Regex("[0-9a-f]{40}")) == true)
        if (activity is TvTestActivity && activity.model.message.isNotBlank()) {
            val message = activity.model.message
            val visible = {
                rule.onAllNodesWithText(message).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
            }
            // A separate dialog may not host the root notice. Wait only when it is mounted.
            if (visible()) rule.waitUntil(15000) {
                rule.mainClock.advanceTimeBy(100)
                activity.model.message.isBlank() || !visible()
            }
        }
        // Compose idle alone does not guarantee that the Surface has been presented.
        Thread.sleep(650)
        val dir = File(activity.getExternalFilesDir(null), "detail-pilot-v2").apply { mkdirs() }
        if (File(dir, "$run-$stage.png").exists()) return
        capturePng(File(dir, "$run-$stage.png"))
        File(dir, "$run-dialogs.jsonl").appendText(JSONObject().put("stage", stage)
            .put("sourceSha", args.getString("sourceSha")).put("requested", args.getString("quality"))
            .put("apkSha256", args.getString("apkSha256")).put("testApkSha256", args.getString("testApkSha256"))
            .put("capture", "Android shell screencap PNG; assertion at call site").toString() + "\n")
    }
}
