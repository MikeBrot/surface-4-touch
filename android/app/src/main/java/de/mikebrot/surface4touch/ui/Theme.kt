package de.mikebrot.surface4touch.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object SurfaceColors {
    val Background = Color(0xFF11131A)
    val Card = Color(0xFF1A1E29)
    val CardSoft = Color(0xFF212636)
    val Border = Color(0xFF2B3247)
    val Foreground = Color(0xFFE6ECFF)
    val Muted = Color(0xFF838FA8)
    val Accent = Color(0xFF7AA2F7)
    val Green = Color(0xFF9ECE6A)
    val Yellow = Color(0xFFE0AF68)
    val Red = Color(0xFFF7768E)
}

private val SurfaceDarkScheme = darkColorScheme(
    primary = SurfaceColors.Accent,
    onPrimary = Color(0xFF0E121B),
    secondary = SurfaceColors.Green,
    tertiary = SurfaceColors.Yellow,
    error = SurfaceColors.Red,
    background = SurfaceColors.Background,
    surface = SurfaceColors.Card,
    onBackground = SurfaceColors.Foreground,
    onSurface = SurfaceColors.Foreground,
    outline = SurfaceColors.Border
)

@Composable
fun SurfaceTouchTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SurfaceDarkScheme,
        content = content
    )
}

@Composable
fun SurfaceCard(
    modifier: Modifier = Modifier,
    borderColor: Color = SurfaceColors.Border,
    backgroundColor: Color = SurfaceColors.Card,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = backgroundColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            content = content
        )
    }
}

@Composable
fun ActionBtn(
    text: String,
    color: Color = SurfaceColors.Accent,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 9.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = color.copy(alpha = 0.20f),
            contentColor = color,
            disabledContainerColor = SurfaceColors.CardSoft,
            disabledContentColor = SurfaceColors.Muted
        ),
        border = BorderStroke(1.dp, color.copy(alpha = if (enabled) 0.55f else 0.20f))
    ) {
        Text(
            text = text,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
