/*
 * Copyright (c) 2026 valo.media GmbH
 * All rights reserved.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */

package media.valo.tower_android

import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File

private const val ARTIFACT_DIRECTORY = "/sdcard/Download/tower-test-screenshots"
private val screenshotName = Regex("[A-Za-z0-9_-]+")

/**
 * Capture a settled device screen as a nonempty PNG for human review.
 * Copy it to shared storage before Gradle uninstalls the app, following Jetnews's pattern.
 * Capture and copy failures fail the test rather than silently omitting the artifact.
 */
fun ComposeTestRule.saveScreenshot(name: String) {
    require(screenshotName.matches(name)) { "Use letters, numbers, underscores or dashes in screenshot names" }
    waitForIdle()
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    val bitmap = checkNotNull(instrumentation.uiAutomation.takeScreenshot()) {
        "Device screenshot capture returned no image"
    }
    val directory = File(checkNotNull(instrumentation.targetContext.getExternalFilesDir(null)), "test-screenshots")
    check(directory.mkdirs() || directory.isDirectory) { "Cannot create $directory" }
    val image = File(directory, "$name.png")
    try {
        image.outputStream().use { stream ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) { "Cannot encode $image" }
        }
    } finally {
        bitmap.recycle()
    }
    check(image.length() > 0) { "Empty screenshot: $image" }

    val target = "$ARTIFACT_DIRECTORY/${image.name}"
    // UiAutomation invokes Runtime.exec, not a shell: no quotes or shell operators.
    check(Regex("[A-Za-z0-9/._-]+").matches(image.absolutePath)) {
        "Screenshot path is not safe for command arguments: $image"
    }
    runDeviceCommand("mkdir -p $ARTIFACT_DIRECTORY")
    runDeviceCommand("cp ${image.absolutePath} $target")
    val size = runDeviceCommand("stat -c %s $target").trim().toLongOrNull()
    check(size == image.length()) { "Screenshot export is missing or incomplete: $target" }
}

private fun runDeviceCommand(command: String): String {
    val descriptor = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
    return ParcelFileDescriptor.AutoCloseInputStream(descriptor).bufferedReader().use { it.readText() }
}
