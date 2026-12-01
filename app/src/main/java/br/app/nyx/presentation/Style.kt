package br.app.nyx.presentation

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

val Accent = Color(0xFF42E8CD)
val Graphite = Color(0xFF202221)
val CanvasNight = Color(0xFF0B0C0C)
val Green = Color(0xFFACCCBB)
val Amber = Color(0xFFD8BF91)
val Crimson = Color(0xFFE1A6A4)
val Muted = Color(0xFFACB2AF)
val Ink = Color(0xFFF1F3F2)
val SurfaceCard = Color(0xFF151717)
val Elevated = Color(0xFF202322)
val Line = Color(0xFF353A38)

fun categoryTint(hex: String) =
    when (hex.uppercase()) {
        "#FFB300" -> Amber
        "#00E676" -> Green
        "#FF3D57" -> Crimson
        else -> Accent
    }

val pt = Locale.forLanguageTag("pt-BR")
val hm: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", pt)
val stamp: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/uuuu HH:mm", pt)

fun money(n: BigDecimal) = NumberFormat.getCurrencyInstance(pt).format(n)

@Composable
fun NyxTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme =
            darkColorScheme(
                primary = Accent,
                onPrimary = Color.Black,
                secondary = Accent,
                tertiary = Green,
                secondaryContainer = Graphite,
                onSecondaryContainer = Accent,
                primaryContainer = Color(0xFF163C36),
                onPrimaryContainer = Ink,
                surfaceContainerLow = SurfaceCard,
                surfaceContainerHighest = Elevated,
                surfaceContainerLowest = CanvasNight,
                surfaceTint = Accent,
                tertiaryContainer = Graphite,
                onTertiaryContainer = Ink,
                errorContainer = Color(0xFF3A2929),
                onErrorContainer = Crimson,
                surfaceContainer = Elevated,
                surfaceContainerHigh = Elevated,
                error = Crimson,
                background = CanvasNight,
                surface = SurfaceCard,
                surfaceVariant = Elevated,
                onSurface = Ink,
                onBackground = Ink,
                onSurfaceVariant = Muted,
                outline = Line,
            ),
        content = content,
    )
}

@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .background(SurfaceCard, RoundedCornerShape(18.dp))
            .border(1.dp, Line, RoundedCornerShape(18.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

@Composable
fun Heading(kicker: String, title: String) {
    Text(
        kicker.uppercase(pt),
        color = Accent,
        letterSpacing = 2.sp,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
    )
    Text(title, color = Ink, fontSize = 32.sp, fontWeight = FontWeight.Bold)
}

@Composable
fun Field(label: String, value: String, update: (String) -> Unit) {
    OutlinedTextField(
        value,
        update,
        Modifier.fillMaxWidth(),
        label = { Text(label) },
        singleLine = true,
    )
}

@Composable
fun Choices(items: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items.forEachIndexed { i, s ->
            FilterChip(selected == i, { onSelect(i) }, label = { Text(s) })
        }
    }
}

@Composable
fun Label(text: String, tint: Color) {
    Surface(shape = RoundedCornerShape(6.dp), color = tint.copy(alpha = .1f)) {
        Text(
            text,
            Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            fontSize = 12.sp,
            color = tint,
        )
    }
}
