package app.serenas.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import app.serenas.R
import app.serenas.core.DayReport
import app.serenas.core.Kind
import app.serenas.core.minuteShares
import app.serenas.core.Rules
import app.serenas.core.Summary
import app.serenas.data.Snapshot
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/**
 * D52: one screen per day, like the system screen time dashboard: a strip of dates, the number
 * for the selected day, its week as bars on an hour axis, and what the day consisted of.
 */
@Composable
fun HomeScreen(ui: UiState, actions: Actions) {
    val snapshot = ui.snapshot
    val today = snapshot?.today
    var selectedEpochDay by rememberSaveable { mutableStateOf<Long?>(null) }
    val byDate: Map<LocalDate, DayReport> = snapshot?.let { s ->
        s.days.associate { it.report.date to it.report } + listOfNotNull(today).associateBy { it.date }
    } ?: emptyMap()
    val selected = selectedEpochDay?.let { LocalDate.ofEpochDay(it) }?.takeIf { it in byDate } ?: today?.date
    val day = selected?.let { byDate[it] }
    val select: (LocalDate) -> Unit = { selectedEpochDay = it.toEpochDay() }

    LazyColumn(
        contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            TopBar(
                // Always one line, so the screen does not jump when another day is picked.
                title = if (selected == null || selected == today?.date) stringResource(R.string.today_date, formatDayMonth(selected ?: LocalDate.now()))
                else formatLongDate(selected),
                onMore = actions::openSettings,
            )
            if (snapshot == null && ui.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        if (!ui.usageAccess) item { WelcomeCard(actions::openUsageAccess, actions::openAppDetails) }
        if (snapshot != null && today != null && selected != null && day != null) {
            item { DateStrip(byDate.keys.sorted(), selected, today.date, select) }
            item { DayCard(day, byDate, today.date, select) }
            // D93: after the first number, the remaining steps one at a time, each can be put off.
            nextStep(ui)?.let { step -> item(key = step) { StepCard(step, actions) } }
            item { BreakdownCard(day, snapshot) { actions.openDay(day.date) } }
        }
    }
}

/**
 * D93: the first screen says what the app is before it asks for anything. Only the usage access
 * is needed for the number; the history Android already keeps makes it appear at once (D19).
 */
@Composable
private fun WelcomeCard(onGrant: () -> Unit, onAppDetails: () -> Unit) {
    // Android 13+ greys out the switch for apps installed from an APK ("restricted settings")
    // until it is allowed in the app's own page. The hint shows once the user has tried.
    var tried by rememberSaveable { mutableStateOf(false) }
    SectionCard(null) {
        Text(stringResource(R.string.welcome_title), style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.welcome_idea), style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.setup_usage), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(stringResource(R.string.welcome_access_why), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(16.dp))
        Button(onClick = { tried = true; onGrant() }) { Text(stringResource(R.string.welcome_grant)) }
        if (tried) {
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.welcome_restricted), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = onAppDetails) { Text(stringResource(R.string.welcome_restricted_open)) }
        }
    }
}

/** The first step still open, in order of how much it adds to the number; null when none. */
private fun nextStep(ui: UiState): String? = when {
    !ui.usageAccess -> null
    ui.healthAvailable && ui.healthMissing && Step.HEALTH !in ui.skipped -> Step.HEALTH
    ui.healthInstallable && Step.HEALTH_INSTALL !in ui.skipped -> Step.HEALTH_INSTALL
    !ui.hasWidget && ui.canPinWidget && Step.WIDGET !in ui.skipped -> Step.WIDGET
    ui.weeklyEnabled && !ui.notificationsAllowed && Step.NOTIFICATIONS !in ui.skipped -> Step.NOTIFICATIONS
    else -> null
}

@Composable
private fun StepCard(step: String, actions: Actions) {
    val (title, why, button, action) = when (step) {
        Step.HEALTH -> StepText(R.string.setup_health, R.string.setup_health_why, R.string.grant, actions::requestHealth)
        Step.HEALTH_INSTALL -> StepText(R.string.setup_health, R.string.setup_health_install_why, R.string.install, actions::installHealth)
        Step.WIDGET -> StepText(R.string.setup_widget, R.string.setup_widget_why, R.string.add, actions::addWidget)
        else -> StepText(R.string.weekly_channel, R.string.setup_weekly_why, R.string.turn_on, actions::enableNotifications)
    }
    SectionCard(null) {
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(stringResource(why), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = action) { Text(stringResource(button)) }
            // Muted like the other text actions (D89): putting it off is not the suggested answer.
            TextButton(onClick = { actions.skip(step) }) {
                Text(stringResource(R.string.not_now), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private data class StepText(val title: Int, val why: Int, val button: Int, val action: () -> Unit)

/** Every day with data, oldest to newest; the selected one is a filled circle. */
@Composable
private fun DateStrip(dates: List<LocalDate>, selected: LocalDate, today: LocalDate, onSelect: (LocalDate) -> Unit) {
    val labels = stringArrayResource(R.array.weekdays_short)
    val state = rememberLazyListState()
    // Keep the selected date in view (a swipe or a bar tap can select one off screen).
    LaunchedEffect(selected, dates.size) {
        val i = dates.indexOf(selected)
        if (i < 0) return@LaunchedEffect
        val visible = state.layoutInfo.visibleItemsInfo.map { it.index }
        if (visible.isEmpty()) state.scrollToItem(maxOf(0, i - 6))
        else if (i !in visible.drop(1).dropLast(1)) state.animateScrollToItem(maxOf(0, i - 3))
    }
    // Seven dates per card width, the circles between the cards' content edges: one left edge for the screen.
    BoxWithConstraints(Modifier.fillMaxWidth()) {
    val slot = (maxWidth - CardPadding * 2) / 7
    val edge = (CardPadding - (slot - 44.dp) / 2).coerceAtLeast(0.dp)
    // Padding outside the row, not content padding: earlier dates are cut at the edge, not shown as slivers.
    LazyRow(state = state, modifier = Modifier.fillMaxWidth().padding(horizontal = edge)) {
        items(dates, key = { it.toEpochDay() }) { date ->
            val isSelected = date == selected
            val description = formatLongDate(date)
            Column(
                Modifier.width(slot).clip(CircleShape)
                    .semantics(mergeDescendants = true) { this.selected = isSelected; contentDescription = description }
                    .clickable { onSelect(date) }.padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    labels[date.dayOfWeek.value - 1], style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                Box(
                    Modifier.size(44.dp).clip(CircleShape)
                        .background(if (isSelected) MaterialTheme.colorScheme.onSurface else androidx.compose.ui.graphics.Color.Transparent),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        date.dayOfMonth.toString(), style = MaterialTheme.typography.titleMedium,
                        color = when {
                            isSelected -> MaterialTheme.colorScheme.surface
                            date == today -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurface
                        },
                    )
                }
            }
        }
    }
    }
}

/**
 * The selected day's number and its week. Weeks are pages (D54): swipe to the previous or next
 * week, and the same weekday there becomes selected. Each week has its own scale, so a record day
 * does not flatten every other week (D94).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DayCard(day: DayReport, byDate: Map<LocalDate, DayReport>, today: LocalDate, onSelect: (LocalDate) -> Unit) {
    val labels = stringArrayResource(R.array.weekdays_short).toList()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    fun mondayOf(d: LocalDate) = d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val first = byDate.keys.minOrNull() ?: today
    val firstMonday = mondayOf(first)
    val weekCount = (java.time.temporal.ChronoUnit.WEEKS.between(firstMonday, mondayOf(today)) + 1).toInt()
    fun pageOf(d: LocalDate) = java.time.temporal.ChronoUnit.WEEKS.between(firstMonday, mondayOf(d)).toInt()

    val pager = rememberPagerState(initialPage = pageOf(day.date)) { weekCount }
    // Date strip or bar tap moved the selection to another week: follow it.
    LaunchedEffect(day.date) {
        val page = pageOf(day.date)
        if (pager.currentPage != page) pager.animateScrollToPage(page)
    }
    val current by rememberUpdatedState(day.date)
    val dates by rememberUpdatedState(byDate.keys)
    val select by rememberUpdatedState(onSelect)
    // A swipe settled on another week: select the same weekday there, within the data.
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { page ->
            if (page == pageOf(current)) return@collect
            val target = firstMonday.plusWeeks(page.toLong()).plusDays((current.dayOfWeek.value - 1).toLong())
            val clamped = when {
                target.isAfter(today) -> today
                target.isBefore(first) -> first
                else -> target
            }
            val pick = if (clamped in dates) clamped else dates.filter { pageOf(it) == page }.minByOrNull {
                kotlin.math.abs(it.toEpochDay() - clamped.toEpochDay())
            }
            if (pick != null) select(pick)
        }
    }

    SectionCard(null) {
        // The rules (day from 04:00, sleep excluded) never change, so they are shown on a tap, not every day.
        var rules by rememberSaveable { mutableStateOf(false) }
        val rulesLabel = stringResource(if (rules) R.string.a11y_rules_hide else R.string.a11y_rules_show)
        Column(Modifier.fillMaxWidth().clickable(onClickLabel = rulesLabel) { rules = !rules }) {
            Text(duration(day.lived), style = MaterialTheme.typography.displaySmall)
            Text(stringResource(R.string.day_caption), style = MaterialTheme.typography.bodyMedium, color = muted)
            if (rules) Text(
                stringResource(R.string.day_strip_hint), Modifier.padding(top = 4.dp),
                style = MaterialTheme.typography.bodyMedium, color = muted,
            )
        }
        Spacer(Modifier.height(20.dp))
        HorizontalPager(state = pager, beyondViewportPageCount = 1) { page ->
            val monday = firstMonday.plusWeeks(page.toLong())
            val week = (0..6).map { monday.plusDays(it.toLong()) }
            val values = week.map { byDate[it]?.lived }
            // Last week's average: it stays put all week and is never based on one or two days (D85).
            val average = Summary.previousWeekAverage(monday) { byDate[it]?.lived }
            Column {
                WeekChart(
                    values = values,
                    labels = labels,
                    selected = week.indexOf(day.date),
                    today = week.indexOf(today),
                    average = average,
                    descriptions = week.mapIndexed { i, d ->
                        val v = values[i]
                        if (v == null) stringResource(R.string.a11y_day_no_data, formatLongDate(d))
                        else stringResource(R.string.a11y_day_value, formatLongDate(d), duration(v))
                    },
                    onSelect = { i -> if (values[i] != null) onSelect(week[i]) },
                )
                Spacer(Modifier.height(8.dp))
                // The dashed line carries no label on the chart; a sample of it here is its legend (D85).
                // Dates and legend share a line when they fit; otherwise the legend moves down whole.
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        formatWeekRange(monday), maxLines = 1,
                        style = MaterialTheme.typography.bodyMedium, color = muted,
                    )
                    if (average != null && average > 0) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            DashSample(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                stringResource(R.string.week_last_week, duration(average)), maxLines = 1,
                                style = MaterialTheme.typography.bodyMedium, color = muted,
                            )
                        }
                    }
                }
            }
        }
    }
}

private const val MIN_WEEK_SCALE = 6 * Rules.HOUR

/** A short piece of the chart's dashed line, used as its legend. */
@Composable
private fun DashSample(color: androidx.compose.ui.graphics.Color) {
    Canvas(Modifier.width(18.dp).height(2.dp)) {
        drawLine(
            color, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), strokeWidth = 1.5.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())),
        )
    }
}

/**
 * Seven bars on an hour axis with grid lines (D52); the axis fits this week (D94), so days can be compared at a glance.
 * The selected day is solid, the others lighter; the dashed line is last week's average, unlabelled:
 * its value and legend are in the line under the chart (D85).
 */
@Composable
private fun WeekChart(
    values: List<Long?>, labels: List<String>, selected: Int, today: Int, average: Long?,
    descriptions: List<String>, onSelect: (Int) -> Unit,
) {
    val fill = kindColor(Kind.JUST_LIVED)
    val other = OtherDayBar
    val grid = MaterialTheme.colorScheme.outlineVariant
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val strong = MaterialTheme.colorScheme.onSurface
    val accent = MaterialTheme.colorScheme.primary
    val axisStyle = MaterialTheme.typography.labelMedium.copy(color = muted)
    val dayStyle = MaterialTheme.typography.labelMedium
    val measurer = rememberTextMeasurer()
    val hourLabel = stringResource(R.string.axis_hours)

    // At least six hours, so that a short Monday morning does not look like a full day.
    val maxValue = maxOf(values.filterNotNull().maxOrNull() ?: 0L, average ?: 0L, MIN_WEEK_SCALE)

    // Each day is its own touch target and screen reader item over the drawn chart.
    Box(Modifier.fillMaxWidth().height(200.dp)) {
    Row(Modifier.matchParentSize().padding(end = 44.dp)) {
        for (i in 0 until 7) Box(
            Modifier.weight(1f).fillMaxHeight()
                .semantics { this.selected = i == selected; contentDescription = descriptions[i] }
                .clickable(interactionSource = null, indication = null, enabled = values[i] != null) { onSelect(i) },
        )
    }
    Canvas(
        Modifier.matchParentSize(),
    ) {
        val axisW = 44.dp.toPx()
        val labelH = 24.dp.toPx()
        val chartH = size.height - labelH
        val chartW = size.width - axisW
        val slotW = chartW / 7f
        val barW = minOf(22.dp.toPx(), slotW * 0.5f)
        // Same rule as the widget: the finest step whose grid lines stay apart, and the top ends on a
        // grid line only when it is close, otherwise the space above the tallest bar is wasted.
        val minGap = 36.dp.toPx()
        val step = listOf(2, 4, 6, 8, 12).map { it * Rules.HOUR }
            .firstOrNull { chartH * it / maxValue >= minGap } ?: (12 * Rules.HOUR)
        val rounded = (maxValue + step - 1) / step * step
        val top = if (maxValue < step || rounded <= maxValue * 115 / 100) rounded else maxValue * 105 / 100
        fun y(v: Long) = chartH * (1f - v.toFloat() / top)

        // Grid with hour labels on the right.
        var g = 0L
        while (g <= top) {
            val gy = y(g)
            drawLine(grid, Offset(0f, gy), Offset(chartW, gy), strokeWidth = 1.dp.toPx())
            if (g > 0) {
                val t = measurer.measure(hourLabel.format(g / Rules.HOUR), axisStyle)
                drawText(t, topLeft = Offset(chartW + 6.dp.toPx(), gy - t.size.height / 2f))
            }
            g += step
        }

        for (i in 0 until 7) {
            val cx = slotW * i + slotW / 2
            val v = values.getOrNull(i)
            if (v != null && v > 0) {
                val h = (chartH - y(v)).coerceAtLeast(barW)
                val topLeft = Offset(cx - barW / 2, chartH - h)
                val r = CornerRadius(barW / 2, barW / 2)
                // Rounded top, flat bottom: the bar stands on the axis, as in the widget.
                val bar = Path().apply { addRoundRect(RoundRect(Rect(topLeft, Size(barW, h)), topLeft = r, topRight = r)) }
                drawPath(bar, if (i == selected) fill else other)
            }
            // Today is marked by its label in the accent, as in the date strip; every bar keeps the same shape.
            val labelColor = when (i) {
                today -> accent
                selected -> strong
                else -> muted
            }
            val t = measurer.measure(labels[i], dayStyle.copy(color = labelColor))
            drawText(t, topLeft = Offset(cx - t.size.width / 2f, chartH + 6.dp.toPx()))
        }

        if (average != null && average > 0) {
            val ay = y(average)
            drawLine(
                strong.copy(alpha = 0.6f), Offset(0f, ay), Offset(chartW, ay), strokeWidth = 1.5.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())),
            )
        }
    }
    }
}

/** What the selected day consisted of; sleep is a separate grey line, outside the number (D51). */
@Composable
private fun BreakdownCard(day: DayReport, snapshot: Snapshot, onOpen: () -> Unit) {
    val historyStart = snapshot.result.segments.firstOrNull()?.start
    val canOpen = historyStart != null && day.start >= historyStart
    val title = if (day.date == snapshot.today?.date) R.string.breakdown_title_today else R.string.breakdown_title
    val open = stringResource(R.string.open_timeline)
    SectionCard(
        stringResource(title),
        footer = if (canOpen) ({ CardAction(open, onOpen, opensScreen = true) }) else null,
    ) {
        // Whole minutes that add up to the headline number, so the rows never disagree with it.
        val minutes = minuteShares(LIVED_KINDS.map { day.byKind.shownMs(it) })
        LIVED_KINDS.forEachIndexed { i, kind ->
            if (minutes[i] > 0) LegendRow(kind, duration(minutes[i] * 60_000))
        }
        // Sleep is not on the chart, so it is not here either (D55); the day screen shows it.
    }
}
