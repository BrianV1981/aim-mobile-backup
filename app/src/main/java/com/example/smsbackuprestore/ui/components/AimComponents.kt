package com.example.smsbackuprestore.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocalCafe
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.smsbackuprestore.ui.theme.AimScrambleText
import com.example.smsbackuprestore.ui.theme.AimUiTheme
import com.example.smsbackuprestore.ui.theme.InterFontFamily
import com.example.smsbackuprestore.ui.theme.JetBrainsMonoFamily
import com.example.smsbackuprestore.ui.theme.LocalAimTokens

/**
 * Hairline-bordered Spotlight card inspired by aim-connect V4 Emerald Matrix.
 */
@Composable
fun AimGlassCard(
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    accentBorder: Color? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val tokens = LocalAimTokens.current
    val bgColor = if (highlighted) tokens.cardActive else tokens.card
    val borderColor = accentBorder ?: if (highlighted) tokens.accent.copy(alpha = 0.45f) else tokens.borderHairline

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = bgColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            content = content
        )
    }
}

/**
 * Pulsing LED status dot matching aim-connect's .status-indicator.connected / .reconnecting / .disconnected.
 */
@Composable
fun AimStatusDot(
    color: Color,
    pulsing: Boolean = false,
    sizeDp: Int = 8
) {
    val alpha = if (pulsing) {
        val transition = rememberInfiniteTransition(label = "ledPulse")
        val animated by transition.animateFloat(
            initialValue = 0.4f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "ledAlpha"
        )
        animated
    } else {
        1.0f
    }

    Box(contentAlignment = Alignment.Center) {
        if (pulsing) {
            Box(
                modifier = Modifier
                    .size((sizeDp + 6).dp)
                    .alpha(alpha * 0.35f)
                    .clip(CircleShape)
                    .background(color)
            )
        }
        Box(
            modifier = Modifier
                .size(sizeDp.dp)
                .alpha(alpha)
                .clip(CircleShape)
                .background(color)
        )
    }
}

@Composable
fun AimMonospacePill(
    text: String,
    accentColor: Color,
    modifier: Modifier = Modifier,
    leadingDot: Boolean = false,
    pulsing: Boolean = false
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(accentColor.copy(alpha = 0.14f))
            .border(1.dp, accentColor.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (leadingDot) {
            AimStatusDot(color = accentColor, pulsing = pulsing, sizeDp = 7)
        }
        Text(
            text = text,
            fontFamily = JetBrainsMonoFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 11.sp,
            color = accentColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun AimSectionLabel(
    text: String,
    modifier: Modifier = Modifier
) {
    val tokens = LocalAimTokens.current
    Text(
        text = text.uppercase(),
        fontFamily = JetBrainsMonoFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp,
        letterSpacing = 1.1.sp,
        color = tokens.accent,
        modifier = modifier
    )
}

/**
 * Compact contextual info icon that opens a plain-English Emerald Matrix explanation dialog.
 */
@Composable
fun AimInfoBubble(
    title: String,
    body: String,
    modifier: Modifier = Modifier
) {
    val tokens = LocalAimTokens.current
    var showDialog by remember { mutableStateOf(false) }

    IconButton(
        onClick = { showDialog = true },
        modifier = modifier.size(28.dp)
    ) {
        Icon(
            imageVector = Icons.Outlined.Info,
            contentDescription = "Info: $title",
            tint = tokens.accentSecondary,
            modifier = Modifier.size(16.dp)
        )
    }

    if (showDialog) {
        AlertDialog(
            onDismissRequest = { showDialog = false },
            containerColor = tokens.card,
            titleContentColor = tokens.textPrimary,
            textContentColor = tokens.textSecondary,
            title = {
                Text(
                    text = title,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
            },
            text = {
                Text(
                    text = body,
                    fontFamily = InterFontFamily,
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = { showDialog = false },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = tokens.accent,
                        contentColor = tokens.accentFg
                    ),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Got it", fontFamily = InterFontFamily, fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}

/**
 * 2x2 visual theme swatch grid modeled directly on aim-connect's .theme-swatch-grid.
 */
@Composable
fun AimThemeSwatchGrid(
    selectedTheme: AimUiTheme,
    onSelect: (AimUiTheme) -> Unit,
    modifier: Modifier = Modifier
) {
    val themes = AimUiTheme.entries
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (rowIdx in themes.indices step 2) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ThemeSwatchCard(
                    theme = themes[rowIdx],
                    selected = themes[rowIdx] == selectedTheme,
                    onClick = { onSelect(themes[rowIdx]) },
                    modifier = Modifier.weight(1f)
                )
                if (rowIdx + 1 < themes.size) {
                    ThemeSwatchCard(
                        theme = themes[rowIdx + 1],
                        selected = themes[rowIdx + 1] == selectedTheme,
                        onClick = { onSelect(themes[rowIdx + 1]) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun ThemeSwatchCard(
    theme: AimUiTheme,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalAimTokens.current
    val borderColor = if (selected) tokens.accent else tokens.borderHairline
    val cardBg = if (selected) tokens.cardActive else tokens.input

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(cardBg)
            .border(if (selected) 1.5.dp else 1.dp, borderColor, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(theme.swatchBg)
                    .border(1.dp, tokens.borderStrong, CircleShape)
            )
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(theme.swatchAccent)
            )
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(theme.swatchSecondary)
            )
            Spacer(modifier = Modifier.weight(1f))
            if (selected) {
                Text(
                    text = "ACTIVE",
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 9.sp,
                    color = tokens.accent
                )
            }
        }
        Column {
            Text(
                text = theme.label,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.sp,
                color = tokens.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = theme.subtitle,
                fontFamily = JetBrainsMonoFamily,
                fontSize = 10.sp,
                color = tokens.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Signature A.I.M. Sovereign Hero Banner ("Own your stack. Don't rent a seat.") with Matrix scramble.
 */
@Composable
fun AimSovereignHeroCard(
    badgeText: String,
    subtitle: String,
    triggerKey: Any? = Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalAimTokens.current
    AimGlassCard(
        modifier = modifier,
        highlighted = true,
        accentBorder = tokens.accent.copy(alpha = 0.35f)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AimMonospacePill(
                text = badgeText,
                accentColor = tokens.accent,
                leadingDot = true,
                pulsing = true
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "Own your stack.",
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 22.sp,
                    letterSpacing = (-0.5).sp,
                    color = tokens.textPrimary,
                    textAlign = TextAlign.Center
                )
                AimScrambleText(
                    text = "Don't rent a seat.",
                    triggerKey = triggerKey,
                    brush = Brush.horizontalGradient(listOf(tokens.accent, tokens.accentSecondary)),
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 22.sp,
                    letterSpacing = (-0.5).sp,
                    textAlign = TextAlign.Center
                )
            }
            Text(
                text = subtitle,
                fontFamily = InterFontFamily,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = tokens.textSecondary,
                textAlign = TextAlign.Center
            )
        }
    }
}

/**
 * Signature A.I.M. Open-Source & Buy Me a Coffee Support Card (ported from aim-grammar).
 */
@Composable
fun AimCoffeeSupportCard(
    appTitleAndVersion: String,
    description: String,
    onOpenCoffee: () -> Unit,
    onOpenGithub: () -> Unit,
    onOpenEcosystem: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalAimTokens.current
    AimGlassCard(
        modifier = modifier,
        accentBorder = tokens.accent.copy(alpha = 0.32f)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = appTitleAndVersion,
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                letterSpacing = 0.6.sp,
                color = tokens.accent,
                textAlign = TextAlign.Center
            )
            Text(
                text = description,
                fontFamily = InterFontFamily,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = tokens.textSecondary,
                textAlign = TextAlign.Center
            )
            Button(
                onClick = onOpenCoffee,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFFFBBF24),
                    contentColor = Color(0xFF09090B)
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Default.LocalCafe,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "BUY ME A COFFEE",
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 12.sp,
                    letterSpacing = 0.5.sp,
                    maxLines = 1
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onOpenGithub,
                    border = BorderStroke(1.dp, tokens.borderStrong),
                    shape = RoundedCornerShape(9.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "[ GITHUB ]",
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        color = tokens.textSecondary,
                        maxLines = 1
                    )
                }
                OutlinedButton(
                    onClick = onOpenEcosystem,
                    border = BorderStroke(1.dp, tokens.borderStrong),
                    shape = RoundedCornerShape(9.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "[ ECOSYSTEM ]",
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        color = tokens.textSecondary,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
