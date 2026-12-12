package blue.deniz.vantage.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import blue.deniz.vantage.ui.ControlHeight
import blue.deniz.vantage.ui.Radius
import blue.deniz.vantage.ui.Text

private const val PICKER_ALPHA = 0.88f
private val LEVEL_PICKER_BORDER = 1.dp

@Composable
internal fun LevelPicker(levels: List<Int>, shownLevel: Int, onPick: (Int) -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier,
        shape = RoundedCornerShape(Radius.sm),
        color = colors.surfaceContainer.copy(alpha = PICKER_ALPHA),
        contentColor = colors.onSurface,
        border = BorderStroke(LEVEL_PICKER_BORDER, colors.outlineVariant),
    ) {
        Column(Modifier.selectableGroup().verticalScroll(rememberScrollState())) {
            for (level in levels) {
                val shown = level == shownLevel
                Box(
                    Modifier
                        .size(ControlHeight.sm)
                        .background(if (shown) colors.primary else Color.Transparent)
                        .selectable(shown, role = Role.RadioButton) { onPick(level) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(levelLabel(level), color = if (shown) colors.onPrimary else colors.onSurface, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}
