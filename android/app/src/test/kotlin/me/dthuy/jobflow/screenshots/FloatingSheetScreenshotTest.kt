package me.dthuy.jobflow.screenshots

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.captureRoboImage
import me.dthuy.jobflow.ui.components.JobFlowSheetOption
import me.dthuy.jobflow.ui.components.JobFlowSheetSurface
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The sheet's card; a Robolectric screenshot does not draw the dialog the sheet lives in. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = RobolectricDeviceQualifiers.Pixel5)
class FloatingSheetScreenshotTest {
    @Test
    fun floating_sheet() = captureRoboImage("src/test/screenshots/floating_sheet.png") {
        JobFlowTheme {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim), Alignment.BottomCenter) {
                JobFlowSheetSurface(title = "Sort by") {
                    JobFlowSheetOption("Newest first", selected = true, onClick = {})
                    JobFlowSheetOption("Best match", selected = false, onClick = {})
                }
            }
        }
    }
}
