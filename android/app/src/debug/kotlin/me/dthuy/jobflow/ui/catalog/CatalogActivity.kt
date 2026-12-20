package me.dthuy.jobflow.ui.catalog

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import me.dthuy.jobflow.ui.components.JobFlowButton
import me.dthuy.jobflow.ui.components.JobFlowButtonSize
import me.dthuy.jobflow.ui.components.JobFlowCard
import me.dthuy.jobflow.ui.components.JobFlowDetailRow
import me.dthuy.jobflow.ui.components.JobFlowSectionHeader
import me.dthuy.jobflow.ui.components.JobFlowSnackbar
import me.dthuy.jobflow.ui.components.JobFlowStatusTag
import me.dthuy.jobflow.ui.components.JobFlowTonalButton
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import me.dthuy.jobflow.ui.theme.Spacing
import me.dthuy.jobflow.ui.theme.screenBackground

/**
 * The design system on a phone, in the order of the "Design system" canvas page, so code and design can be compared
 * side by side. Debug builds only. Copy here is sample text, not product strings.
 */
class CatalogActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { JobFlowTheme { CatalogScreen() } }
    }
}

@Composable
internal fun CatalogScreen() {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .systemBarsPadding(),
        contentPadding = PaddingValues(Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.lg),
    ) {
        item(key = "title") { Text("Vivid design system", style = MaterialTheme.typography.displaySmall) }
        item(key = "colors") { ColorsSection() }
        item(key = "type") { TypeSection() }
        item(key = "buttons") { ButtonsSection() }
        item(key = "surfaces") { SurfacesSection() }
        item(key = "snackbars") { SnackbarsSection() }
    }
}

@Composable
private fun ColorsSection() {
    val scheme = MaterialTheme.colorScheme
    val tokens = JobFlowTheme.tokens
    CatalogSection("1 · Token: màu") {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            listOf(
                scheme.primary,
                scheme.onSurfaceVariant,
                scheme.outline,
                tokens.disabled,
                scheme.surface,
                tokens.field,
                scheme.background,
                tokens.quiet,
                scheme.outlineVariant,
                scheme.error,
            ).forEach { Swatch(it) }
        }
        Box(
            Modifier.fillMaxWidth().height(
                64.dp,
            ).clip(MaterialTheme.shapes.extraLarge).screenBackground(tokens),
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            listOf(
                "role" to tokens.role,
                "level" to tokens.level,
                "place" to tokens.place,
                "mode" to tokens.mode,
                "salary" to tokens.salary,
                "exclude" to tokens.exclude,
                "applied" to tokens.applied,
                "interview" to tokens.interview,
                "rejected" to tokens.rejected,
                "skipped" to tokens.skipped,
                "ai" to tokens.ai,
                "warning" to tokens.warning,
            ).forEach { (name, tone) -> JobFlowStatusTag(name, tone) }
        }
    }
}

@Composable
private fun Swatch(color: Color) {
    Box(Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(color))
}

@Composable
private fun TypeSection() {
    val type = MaterialTheme.typography
    CatalogSection("1 · Token: chữ") {
        listOf<Pair<String, TextStyle>>(
            "displayMedium" to type.displayMedium,
            "displaySmall" to type.displaySmall,
            "headlineMedium" to type.headlineMedium,
            "titleLarge" to type.titleLarge,
            "titleMedium" to type.titleMedium,
            "bodyMedium" to type.bodyMedium,
            "bodySmall" to type.bodySmall,
            "labelSmall" to type.labelSmall,
        ).forEach { (name, style) ->
            Text(name, style = type.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Bạn muốn tìm việc gì?", style = style)
        }
    }
}

@Composable
private fun ButtonsSection() {
    CatalogSection("2 · Nút") {
        JobFlowButton("Tiếp tục", onClick = {})
        JobFlowButton("Đánh giá", onClick = {}, size = JobFlowButtonSize.Small, icon = Icons.Default.Add)
        JobFlowButton("Tiếp tục", onClick = {}, loading = true)
        JobFlowButton("Tiếp tục", onClick = {}, enabled = false)
        JobFlowTonalButton("Để sau", onClick = {}, size = JobFlowButtonSize.Medium)
        JobFlowTonalButton("Để sau", onClick = {}, size = JobFlowButtonSize.Medium, enabled = false)
    }
}

@Composable
private fun SurfacesSection() {
    CatalogSection("4 · Thẻ và hàng") {
        JobFlowCard {
            JobFlowSectionHeader("Tiêu đề panel")
            JobFlowDetailRow("Máy chủ", "kết nối được")
            JobFlowDetailRow("Cơ sở dữ liệu", "ok")
        }
    }
}

@Composable
private fun SnackbarsSection() {
    CatalogSection("5 · Snackbar") {
        JobFlowSnackbar("Đã lưu vào Đang ứng tuyển", actionLabel = "Hoàn tác")
        JobFlowSnackbar("Không có kết nối mạng.", icon = Icons.Default.Warning, onDismiss = {})
        JobFlowSnackbar("Đã cập nhật hồ sơ")
    }
}

@Composable
private fun CatalogSection(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.ms)) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        content()
    }
}

@Preview(showBackground = true, heightDp = 2000)
@Composable
private fun CatalogPreview() {
    JobFlowTheme { CatalogScreen() }
}
