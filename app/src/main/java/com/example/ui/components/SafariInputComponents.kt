package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.FocusedWebInput
import com.example.data.WebDateTimePickerRequest
import com.example.data.WebFormInputType
import com.example.motion.SafariPhysics
import com.example.ui.icons.SafariGlyph
import com.example.ui.icons.SafariIconType
import com.example.ui.icons.SpringGlassIconButton
import com.example.ui.theme.LocalSafariTokens
import com.example.ui.theme.SafariTabularFamily
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Locale

/**
 * iOS 27 Safari-style MaterialGlass Keyboard Accessory Bar floating directly above the IME
 * (`Keys.png`, `Keyboards.png`, `Text`/`Email`/`Numbers`/`Decimal`/`Phone` reference states).
 */
@Composable
fun KeyboardAccessoryBar(
    focusedInput: FocusedWebInput,
    stiffnessScale: Float,
    reducedMotion: Boolean,
    onPrevField: () -> Unit,
    onNextField: () -> Unit,
    onInsertKey: (String) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalSafariTokens.current
    val quickKeys = remember(focusedInput.type) {
        when (focusedInput.type) {
            WebFormInputType.Email -> listOf("@", ".com", ".jp", "_", ".")
            WebFormInputType.Url -> listOf("https://", ".com", ".jp", "/", "www.")
            WebFormInputType.Decimal -> listOf(".", "-", ",")
            WebFormInputType.Number -> listOf("-", "00")
            WebFormInputType.Phone -> listOf("+", "-", "(", ")")
            WebFormInputType.Search -> listOf(".com", "site:", "\"")
            else -> emptyList()
        }
    }

    MaterialGlassSurface(
        shape = CircleShape,
        elevation = 16.dp,
        modifier = modifier
            .fillMaxWidth()
            .height(50.dp)
            .testTag("keyboard_accessory_bar"),
    ) {
        GlassTopHighlight()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            SpringGlassIconButton(
                icon = SafariIconType.FindUp,
                contentDescription = "前の入力欄",
                testTag = "kbd_prev_field",
                enabled = focusedInput.canPrev,
                iconSize = 18.dp,
                stiffnessScale = stiffnessScale,
                reducedMotion = reducedMotion,
                onClick = onPrevField,
            )
            SpringGlassIconButton(
                icon = SafariIconType.FindDown,
                contentDescription = "次の入力欄",
                testTag = "kbd_next_field",
                enabled = focusedInput.canNext,
                iconSize = 18.dp,
                stiffnessScale = stiffnessScale,
                reducedMotion = reducedMotion,
                onClick = onNextField,
            )

            // Center contextual key caps or active input type pill
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            ) {
                if (quickKeys.isEmpty()) {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(tokens.surfaceSecondary.copy(alpha = 0.72f))
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        SafariGlyph(
                            icon = SafariIconType.Keyboard,
                            tint = tokens.inkSecondary,
                            size = 13.dp,
                            glassReflection = false,
                        )
                        Text(
                            text = focusedInput.type.label,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = tokens.inkSecondary,
                            maxLines = 1,
                        )
                    }
                } else {
                    quickKeys.forEach { key ->
                        KeyCapChip(
                            label = key,
                            stiffnessScale = stiffnessScale,
                            reducedMotion = reducedMotion,
                            onClick = { onInsertKey(key) },
                        )
                    }
                }
            }

            SpringGlassIconButton(
                icon = SafariIconType.Check,
                contentDescription = "完了",
                testTag = "kbd_done_button",
                tint = tokens.accent,
                iconSize = 19.dp,
                stiffnessScale = stiffnessScale,
                reducedMotion = reducedMotion,
                onClick = onDone,
            )
        }
    }
}

/**
 * Rounded tactile key cap styled after `Keys.png` / `Keyboards.png` with 48.dp touch target
 * and spring TapRebound compression.
 */
@Composable
fun KeyCapChip(
    label: String,
    stiffnessScale: Float,
    reducedMotion: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalSafariTokens.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.90f else 1f,
        animationSpec = SafariPhysics.floatSpec(SafariPhysics.TapRebound, stiffnessScale, reducedMotion),
        label = "keycap_scale_$label",
    )

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (tokens.isDark) Color(0xFF3A3A3E) else Color.White.copy(alpha = 0.92f)
            )
            .border(
                width = 0.6.dp,
                color = if (tokens.isDark) Color(0x28FFFFFF) else Color(0x1E000000),
                shape = RoundedCornerShape(10.dp),
            )
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true, color = tokens.accent.copy(alpha = 0.22f)),
                onClick = onClick,
            )
            .padding(horizontal = 11.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
            ),
            color = tokens.inkPrimary,
            maxLines = 1,
        )
    }
}

/**
 * iOS 27 Safari-style MaterialGlass Date & Time Picker bottom sheet
 * matching `Date Light/Dark.png`, `Time Light/Dark.png`, and `Date Picker.png`.
 */
@Composable
fun SafariDateTimePickerSheet(
    request: WebDateTimePickerRequest,
    stiffnessScale: Float,
    reducedMotion: Boolean,
    onConfirm: (String) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalSafariTokens.current
    val scope = rememberCoroutineScope()
    val dragOffsetY = remember { Animatable(0f) }
    var visible by remember { mutableStateOf(false) }

    BackHandler(onBack = onDismiss)
    LaunchedEffect(Unit) { visible = true }

    val slideProgress by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = SafariPhysics.floatSpec(SafariPhysics.SheetExpand, stiffnessScale, reducedMotion),
        label = "datetime_sheet_slide",
    )

    // Parse initial value using java.util.Calendar (safe across API 24+)
    val initialCal = remember(request.currentValue) {
        Calendar.getInstance().apply {
            val raw = request.currentValue.trim()
            val datePart = raw.substringBefore("T").takeIf { it.matches(Regex("""\d{4}-\d{2}-\d{2}""")) }
            val timePart = when {
                raw.contains("T") -> raw.substringAfter("T").take(5)
                raw.matches(Regex("""\d{2}:\d{2}.*""")) -> raw.take(5)
                else -> null
            }
            if (datePart != null) {
                val parts = datePart.split("-")
                set(Calendar.YEAR, parts[0].toIntOrNull() ?: get(Calendar.YEAR))
                set(Calendar.MONTH, ((parts[1].toIntOrNull() ?: 1) - 1).coerceIn(0, 11))
                set(Calendar.DAY_OF_MONTH, (parts[2].toIntOrNull() ?: 1).coerceIn(1, 31))
            }
            if (timePart != null && timePart.contains(":")) {
                val t = timePart.split(":")
                set(Calendar.HOUR_OF_DAY, (t[0].toIntOrNull() ?: 0).coerceIn(0, 23))
                set(Calendar.MINUTE, (t[1].toIntOrNull() ?: 0).coerceIn(0, 59))
            }
        }
    }

    var selectedYear by remember { mutableIntStateOf(initialCal.get(Calendar.YEAR)) }
    var selectedMonth by remember { mutableIntStateOf(initialCal.get(Calendar.MONTH)) }
    var selectedDay by remember { mutableIntStateOf(initialCal.get(Calendar.DAY_OF_MONTH)) }
    var selectedHour by remember { mutableIntStateOf(initialCal.get(Calendar.HOUR_OF_DAY)) }
    var selectedMinute by remember { mutableIntStateOf(initialCal.get(Calendar.MINUTE)) }

    var activeTab by remember(request.mode) {
        mutableIntStateOf(if (request.mode == WebFormInputType.Time) 1 else 0)
    }

    fun formatResult(): String = when (request.mode) {
        WebFormInputType.Time -> String.format(Locale.US, "%02d:%02d", selectedHour, selectedMinute)
        WebFormInputType.DateTime -> String.format(
            Locale.US,
            "%04d-%02d-%02dT%02d:%02d",
            selectedYear,
            selectedMonth + 1,
            selectedDay,
            selectedHour,
            selectedMinute,
        )
        else -> String.format(Locale.US, "%04d-%02d-%02d", selectedYear, selectedMonth + 1, selectedDay)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.36f * slideProgress.coerceIn(0f, 1f)))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            ),
        contentAlignment = Alignment.BottomCenter,
    ) {
        MaterialGlassSurface(
            shape = RoundedCornerShape(topStart = tokens.sheetOuterRadius, topEnd = tokens.sheetOuterRadius),
            elevation = 24.dp,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                )
                .graphicsLayer {
                    translationY = (1f - slideProgress) * 440.dp.toPx() + dragOffsetY.value.coerceAtLeast(0f)
                }
                .pointerInput(Unit) {
                    val tracker = VelocityTracker()
                    detectVerticalDragGestures(
                        onDragStart = { tracker.resetTracking() },
                        onVerticalDrag = { change, amount ->
                            change.consume()
                            tracker.addPosition(change.uptimeMillis, change.position)
                            val next = (dragOffsetY.value + amount).coerceAtLeast(0f)
                            scope.launch { dragOffsetY.snapTo(next) }
                        },
                        onDragEnd = {
                            val vy = tracker.calculateVelocity().y
                            if (dragOffsetY.value > 180f || vy > 760f) {
                                onDismiss()
                            } else {
                                scope.launch {
                                    dragOffsetY.animateTo(
                                        0f,
                                        SafariPhysics.floatSpec(SafariPhysics.SheetExpand, stiffnessScale, reducedMotion),
                                        initialVelocity = vy,
                                    )
                                }
                            }
                        },
                    )
                }
                .clickable(enabled = false) {},
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .size(width = 38.dp, height = 4.5.dp)
                        .clip(CircleShape)
                        .background(tokens.inkTertiary.copy(alpha = 0.45f)),
                )

                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    SpringGlassIconButton(
                        icon = SafariIconType.Trash,
                        contentDescription = "クリア",
                        testTag = "picker_clear_button",
                        tint = tokens.destructive,
                        iconSize = 18.dp,
                        stiffnessScale = stiffnessScale,
                        reducedMotion = reducedMotion,
                        onClick = onClear,
                    )
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = request.label,
                            style = MaterialTheme.typography.titleLarge,
                            color = tokens.inkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = formatResult().replace("T", " "),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = SafariTabularFamily),
                            color = tokens.accent,
                        )
                    }
                    SpringGlassIconButton(
                        icon = SafariIconType.Check,
                        contentDescription = "決定",
                        testTag = "picker_confirm_button",
                        tint = tokens.accent,
                        iconSize = 20.dp,
                        stiffnessScale = stiffnessScale,
                        reducedMotion = reducedMotion,
                        onClick = { onConfirm(formatResult()) },
                    )
                }

                // Segmented Date / Time toggle for datetime-local
                if (request.mode == WebFormInputType.DateTime) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(tokens.surfaceSecondary)
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        listOf("日付" to SafariIconType.Calendar, "時刻" to SafariIconType.History).forEachIndexed { idx, (lbl, ico) ->
                            val selected = activeTab == idx
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(40.dp)
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(if (selected) tokens.surface else Color.Transparent)
                                    .clickable { activeTab = idx },
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                SafariGlyph(
                                    icon = ico,
                                    tint = if (selected) tokens.accent else tokens.inkSecondary,
                                    size = 15.dp,
                                    glassReflection = false,
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = lbl,
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    ),
                                    color = if (selected) tokens.accent else tokens.inkSecondary,
                                )
                            }
                        }
                    }
                }

                if (request.mode == WebFormInputType.Date || (request.mode == WebFormInputType.DateTime && activeTab == 0)) {
                    CalendarGridPicker(
                        year = selectedYear,
                        month = selectedMonth,
                        selectedDay = selectedDay,
                        onChangeMonth = { delta ->
                            val cal = Calendar.getInstance().apply {
                                set(Calendar.YEAR, selectedYear)
                                set(Calendar.MONTH, selectedMonth)
                                set(Calendar.DAY_OF_MONTH, 1)
                                add(Calendar.MONTH, delta)
                            }
                            selectedYear = cal.get(Calendar.YEAR)
                            selectedMonth = cal.get(Calendar.MONTH)
                            val maxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
                            if (selectedDay > maxDay) selectedDay = maxDay
                        },
                        onSelectDay = { selectedDay = it },
                    )
                } else {
                    TimeWheelPicker(
                        hour = selectedHour,
                        minute = selectedMinute,
                        onHourChange = { selectedHour = it },
                        onMinuteChange = { selectedMinute = it },
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))
            }
        }
    }
}

@Composable
private fun CalendarGridPicker(
    year: Int,
    month: Int,
    selectedDay: Int,
    onChangeMonth: (Int) -> Unit,
    onSelectDay: (Int) -> Unit,
) {
    val tokens = LocalSafariTokens.current
    val calInfo = remember(year, month) {
        val c = Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month)
            set(Calendar.DAY_OF_MONTH, 1)
        }
        val firstDayOfWeek = c.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY // 0..6
        val daysInMonth = c.getActualMaximum(Calendar.DAY_OF_MONTH)
        firstDayOfWeek to daysInMonth
    }
    val weekHeaders = listOf("日", "月", "火", "水", "木", "金", "土")

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${year}年 ${month + 1}月",
                style = MaterialTheme.typography.titleLarge.copy(fontFamily = SafariTabularFamily),
                color = tokens.inkPrimary,
                modifier = Modifier.padding(start = 6.dp),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                SpringGlassIconButton(
                    icon = SafariIconType.Back,
                    contentDescription = "前の月",
                    testTag = "picker_prev_month",
                    iconSize = 17.dp,
                    onClick = { onChangeMonth(-1) },
                )
                SpringGlassIconButton(
                    icon = SafariIconType.Forward,
                    contentDescription = "次の月",
                    testTag = "picker_next_month",
                    iconSize = 17.dp,
                    onClick = { onChangeMonth(1) },
                )
            }
        }

        Row(modifier = Modifier.fillMaxWidth()) {
            weekHeaders.forEachIndexed { idx, label ->
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                    color = when (idx) {
                        0 -> tokens.destructive.copy(alpha = 0.85f)
                        6 -> tokens.accent.copy(alpha = 0.85f)
                        else -> tokens.inkSecondary
                    },
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        val leadingBlanks = calInfo.first
        val totalDays = calInfo.second
        val cells = List(leadingBlanks) { 0 } + (1..totalDays).toList()

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            cells.chunked(7).forEach { week ->
                Row(modifier = Modifier.fillMaxWidth()) {
                    week.forEach { day ->
                        if (day == 0) {
                            Spacer(modifier = Modifier.weight(1f).height(42.dp))
                        } else {
                            val selected = day == selectedDay
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .height(40.dp)
                                    .clip(CircleShape)
                                    .background(if (selected) tokens.accent else Color.Transparent)
                                    .clickable { onSelectDay(day) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "$day",
                                    style = MaterialTheme.typography.bodyLarge.copy(
                                        fontFamily = SafariTabularFamily,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                    ),
                                    color = if (selected) tokens.onAccent else tokens.inkPrimary,
                                )
                            }
                        }
                    }
                    repeat(7 - week.size) {
                        Spacer(modifier = Modifier.weight(1f).height(42.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun TimeWheelPicker(
    hour: Int,
    minute: Int,
    onHourChange: (Int) -> Unit,
    onMinuteChange: (Int) -> Unit,
) {
    val tokens = LocalSafariTokens.current
    val hours = remember { (0..23).toList() }
    val minutes = remember { (0..59).toList() }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(210.dp),
        contentAlignment = Alignment.Center,
    ) {
        // iOS-style centered selection lens strip
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(42.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(tokens.surfaceSecondary.copy(alpha = if (tokens.isDark) 0.72f else 0.90f))
                .border(0.6.dp, tokens.divider, RoundedCornerShape(12.dp)),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NumberWheelColumn(
                items = hours,
                selected = hour,
                onSelected = onHourChange,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = ":",
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontFamily = SafariTabularFamily,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = tokens.inkPrimary,
            )
            NumberWheelColumn(
                items = minutes,
                selected = minute,
                onSelected = onMinuteChange,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun NumberWheelColumn(
    items: List<Int>,
    selected: Int,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalSafariTokens.current
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = selected.coerceIn(0, items.lastIndex))
    val centeredIndex by remember {
        derivedStateOf {
            (listState.firstVisibleItemIndex + if (listState.firstVisibleItemScrollOffset > 28) 1 else 0)
                .coerceIn(0, items.lastIndex)
        }
    }

    LaunchedEffect(centeredIndex) {
        val nextVal = items.getOrNull(centeredIndex)
        if (nextVal != null && nextVal != selected) {
            onSelected(nextVal)
        }
    }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(vertical = 84.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.height(210.dp),
    ) {
        items(items.size) { index ->
            val value = items[index]
            val dist = kotlin.math.abs(index - centeredIndex)
            val alpha = when (dist) {
                0 -> 1f
                1 -> 0.58f
                else -> 0.28f
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp)
                    .clickable { onSelected(value) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = String.format(Locale.US, "%02d", value),
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontFamily = SafariTabularFamily,
                        fontSize = if (dist == 0) 24.sp else 19.sp,
                        fontWeight = if (dist == 0) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                    color = tokens.inkPrimary.copy(alpha = alpha),
                )
            }
        }
    }
}
