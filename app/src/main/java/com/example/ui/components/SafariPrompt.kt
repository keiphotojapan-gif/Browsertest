package com.example.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.motion.rememberSystemReducedMotion
import com.example.ui.theme.LocalSafariTokens

@Composable
fun SafariPrompt(
    title: String,
    message: String? = null,
    confirmLabel: String = "OK",
    cancelLabel: String? = "キャンセル",
    confirmEnabled: Boolean = true,
    destructive: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    val tokens = LocalSafariTokens.current
    val reduced = rememberSystemReducedMotion()
    var appeared by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { appeared = true }
    val motion by animateFloatAsState(
        if (appeared || reduced) 1f else 0f,
        spring(dampingRatio = 0.92f, stiffness = 550f),
        label = "safari_alert"
    )
    Dialog(onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val shape = RoundedCornerShape(28.dp)
        Column(
            Modifier.padding(horizontal = 24.dp).widthIn(max = 330.dp).fillMaxWidth()
                .graphicsLayer {
                    val p = motion.coerceIn(0f, 1f)
                    alpha = p
                    scaleX = 0.94f + 0.06f * p
                    scaleY = scaleX
                    translationY = (1f - p) * 8.dp.toPx()
                }.clip(shape)
                .background(if (tokens.isDark) Color(0xFF262629) else Color(0xFFF6F6F8)),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(title, color = tokens.inkPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center)
                if (!message.isNullOrBlank()) Text(message, color = tokens.inkSecondary,
                    fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.Center)
                content()
            }
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(tokens.divider))
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                if (cancelLabel != null) {
                    SafariPromptAction(cancelLabel, tokens.accent, Modifier.weight(1f), true, onDismiss)
                    Box(Modifier.width(0.5.dp).height(48.dp).background(tokens.divider))
                }
                SafariPromptAction(confirmLabel,
                    if (destructive) tokens.destructive else tokens.accent,
                    Modifier.weight(1f), confirmEnabled, onConfirm, strong = true)
            }
        }
    }
}

@Composable
private fun SafariPromptAction(label: String, color: Color, modifier: Modifier, enabled: Boolean,
    action: () -> Unit, strong: Boolean = false) {
    Box(modifier.heightIn(min = 48.dp).clickable(enabled = enabled, role = Role.Button,
        onClick = action).padding(horizontal = 8.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
        Text(label, color = color.copy(alpha = if (enabled) 1f else 0.4f),
            fontSize = 17.sp, fontWeight = if (strong) FontWeight.SemiBold else FontWeight.Normal,
            textAlign = TextAlign.Center)
    }
}

@Composable
fun SafariPromptField(label: String, value: String, onValueChange: (String) -> Unit,
    keyboard: KeyboardType = KeyboardType.Text, tag: String = "") {
    val tokens = LocalSafariTokens.current
    BasicTextField(value = value, onValueChange = onValueChange, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        textStyle = TextStyle(color = tokens.inkPrimary, fontSize = 16.sp),
        cursorBrush = SolidColor(tokens.accent),
        modifier = Modifier.fillMaxWidth().testTag(tag).clip(RoundedCornerShape(12.dp))
            .background(tokens.surfaceSecondary).heightIn(min = 44.dp),
        decorationBox = { inner ->
            Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
                contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) Text(label, color = tokens.inkSecondary, fontSize = 16.sp)
                inner()
            }
        })
}
