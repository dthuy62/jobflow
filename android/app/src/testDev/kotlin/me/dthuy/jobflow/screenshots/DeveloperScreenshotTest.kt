package me.dthuy.jobflow.screenshots

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.captureRoboImage
import me.dthuy.jobflow.ui.settings.DevPushStatus
import me.dthuy.jobflow.ui.settings.DevPushUiState
import me.dthuy.jobflow.ui.settings.DeveloperGroupContent
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import me.dthuy.jobflow.ui.theme.Spacing
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The dev flavor's Developer group in Settings; prod has none. Recorded like `ScreenshotTest`. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = RobolectricDeviceQualifiers.Pixel5)
class DeveloperScreenshotTest {
    @Test
    fun developer_group_received() = snap("developer_group_received", DevPushUiState(status = DevPushStatus.Received))

    @Test
    fun developer_group_failed_notifications_off() = snap(
        "developer_group_failed_notifications_off",
        DevPushUiState(status = DevPushStatus.Failed("403 PERMISSION_DENIED SENDER_ID_MISMATCH")),
        notificationsOn = false,
    )

    private fun snap(name: String, state: DevPushUiState, notificationsOn: Boolean = true) =
        captureRoboImage("src/test/screenshots/$name.png") {
            JobFlowTheme {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(Spacing.md)) {
                    DeveloperGroupContent(state, notificationsOn, onTypeChosen = {
                    }, onSend = {}, onOpenNotificationSettings = {})
                }
            }
        }
}
