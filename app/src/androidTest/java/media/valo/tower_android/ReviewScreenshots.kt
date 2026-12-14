/******************************************************************************
 * Copyright (c) 2026 valo.media GmbH                                         *
 * All rights reserved.                                                       *
 *                                                                            *
 * This program is free software: you can redistribute it and/or modify       *
 * it under the terms of the GNU Affero General Public License as             *
 * published by the Free Software Foundation, either version 3 of the         *
 * License, or (at your option) any later version.                            *
 *                                                                            *
 * This program is distributed in the hope that it will be useful,            *
 * but WITHOUT ANY WARRANTY; without even the implied warranty of             *
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the              *
 * GNU Affero General Public License for more details.                        *
 *                                                                            *
 * You should have received a copy of the GNU Affero General Public License   *
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.     *
 ******************************************************************************/

package media.valo.tower_android

import android.graphics.Bitmap
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File

/**
 * Saves full-device PNGs for human review, not golden-image comparisons.
 * Gradle pulls [additionalTestOutputDir] automatically after connected tests.
 * Direct runner invocations fall back to the target app's external files directory.
 * Callers settle the UI before checkpoints; failure capture deliberately skips idle waits.
 *
 * @param scenario Stable directory name distinguishing this test's checkpoints.
 */
class ReviewScreenshots(private val scenario: String) {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val additionalTestOutputDir = InstrumentationRegistry.getArguments()
        .getString("additionalTestOutputDir")
        ?.takeIf { it.isNotBlank() }
        ?.let(::File)
        ?: File(checkNotNull(instrumentation.targetContext.getExternalFilesDir(null)), "review-output")

    /** Captures one named checkpoint, failing rather than silently omitting review evidence. */
    fun capture(checkpoint: String) {
        val directory = File(additionalTestOutputDir, "screenshots/$scenario")
        check(directory.isDirectory || directory.mkdirs()) { "Cannot create $directory" }
        val bitmap = checkNotNull(instrumentation.uiAutomation.takeScreenshot()) {
            "Could not capture $scenario/$checkpoint"
        }
        val file = File(directory, "$checkpoint.png")
        try {
            file.outputStream().use { output ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                    "Could not write $file"
                }
            }
        } finally {
            bitmap.recycle()
        }
        Log.i("ReviewScreenshots", "Saved $file")
    }
}
