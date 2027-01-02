package com.nvllz.stepsy.ui

import android.app.Activity
import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.*
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nvllz.stepsy.R
import com.nvllz.stepsy.ui.components.*
import com.nvllz.stepsy.service.HealthConnectManager
import com.nvllz.stepsy.ui.hint.HintManager
import com.nvllz.stepsy.ui.hint.HintMonthSwipePreview
import com.nvllz.stepsy.ui.hint.HintStepCountPreview
import com.nvllz.stepsy.ui.hint.HintSwipePreview
import com.nvllz.stepsy.ui.theme.Chivo
import com.nvllz.stepsy.ui.theme.StepsyTheme
import com.nvllz.stepsy.util.AppPreferences
import com.nvllz.stepsy.util.Database
import com.nvllz.stepsy.util.Util
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

private fun calToDow(cal: Int): DayOfWeek = DayOfWeek.of((cal + 5) % 7 + 1)

private fun formatDayHeader(d: LocalDate, format: SimpleDateFormat): String =
    format.format(Date(Util.dateStringToCalendarMillis(d.toString())))

private fun monthIndex(s: Selection): Int? =
    (s as? Selection.Month)?.let { (y, m) -> y * 12 + m }

private val chartControlsPadding = 4.dp
private val chartToggleGap = 12.dp
private val chartToggleSize = 32.dp
private const val STREAK_ENTER_MS = 250
private const val STREAK_EXIT_MS = 120
private const val STREAK_PILL_LAYOUT_MS = 60

@Composable
private fun <T> rememberRefreshed(vararg keys: Any?, compute: () -> T): T {
    val latest by rememberUpdatedState(compute)
    val state = remember { mutableStateOf(compute()) }
    val first = remember { booleanArrayOf(true) }
    LaunchedEffect(*keys) {
        if (first[0]) { first[0] = false; return@LaunchedEffect }
        state.value = withContext(Dispatchers.IO) { latest() }
    }
    return state.value
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HomeScreen(
    steps: Int,
    paused: Boolean,
    onTogglePause: () -> Unit,
    onPauseOptions: () -> Unit,
    onUpdateSteps: (Int) -> Unit,
    stepsBlocked: Boolean = false,
    onFixSteps: () -> Unit = {},
    onOpen: (Class<out Activity>, Int?) -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    var filterRowHeight by remember { mutableIntStateOf(0) }
    var filterRowApplied by remember { mutableStateOf(false) }
    val filterRowHidden by remember {
        derivedStateOf { filterRowHeight > 0 && scroll.value >= filterRowHeight }
    }

    val fabShown = remember { mutableStateOf(true) }
    val fabPulse = remember { Animatable(1f) }
    var fabPulseArmed by remember { mutableStateOf(false) }
    LaunchedEffect(paused) {
        if (fabPulseArmed && paused) {
            fabPulse.snapTo(1f)
            fabPulse.animateTo(1.06f, tween(130, easing = FastOutSlowInEasing))
            fabPulse.animateTo(1f, tween(200, easing = FastOutSlowInEasing))
        }
        fabPulseArmed = true
    }
    LaunchedEffect(scroll, filterRowHeight) {
        var concealedNow = false
        if (!filterRowApplied && filterRowHeight > 0) {
            scroll.scrollTo(filterRowHeight)
            filterRowApplied = true
            concealedNow = true
        }

        var prev = scroll.value
        if (concealedNow) fabShown.value = true
        snapshotFlow { scroll.value }.collect { value ->
            val delta = value - prev
            prev = value
            when {
                value <= 0 -> fabShown.value = true
                delta > 2 -> fabShown.value = false
                delta < -2 -> fabShown.value = true
            }
        }
    }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(300)
        if (filterRowHeight == 0) filterRowApplied = true
    }
    val today = Util.logicalToday()

    var showHeroHint by remember { mutableStateOf(false) }
    var heroHintDialog by rememberSaveable { mutableStateOf(false) }
    var showCalendarHint by remember { mutableStateOf(false) }
    var calendarHintDialog by rememberSaveable { mutableStateOf(false) }
    var showStepHint by remember { mutableStateOf(false) }
    var stepHintDialog by rememberSaveable { mutableStateOf(false) }
    val stepCountRect = remember { mutableStateOf<Rect?>(null) }
    val calendarTitleRect = remember { mutableStateOf<Rect?>(null) }
    val rootOrigin = remember { mutableStateOf(Offset.Zero) }
    val rootSize = remember { mutableStateOf(IntSize.Zero) }
    val scrollViewportTop = remember { mutableStateOf(0f) }
    val heroHintJitter = remember { Random.nextInt(0, 4) to Random.nextInt(-2, 3) }
    val calendarHintJitter = remember { Random.nextInt(0, 3) to Random.nextInt(-1, 2) }
    val stepHintJitter = remember { Random.nextInt(0, 3) to Random.nextInt(-2, 2) }
    val hintPrefs by remember {
        combine(AppPreferences.hintsSeenFlow(), AppPreferences.hintsDisabledFlow()) { seen, disabled ->
            seen to disabled
        }
    }.collectAsStateWithLifecycle<Pair<Set<String>, Boolean>?>(initialValue = null)
    LaunchedEffect(hintPrefs) {
        val prefs = hintPrefs ?: return@LaunchedEffect
        val (seen, disabled) = prefs
        if (disabled) {
            showHeroHint = false
            showCalendarHint = false
            showStepHint = false
            return@LaunchedEffect
        }
        val (hero, calendar, step) = withContext(Dispatchers.IO) {
            Triple(
                HintManager.shouldShow(
                    ctx,
                    HintManager.HERO_SWIPE,
                    seen,
                    disabled,
                    HintManager.HERO_SWIPE_MIN_AGE_MS,
                ),
                HintManager.shouldShow(ctx, HintManager.CALENDAR_MONTH, seen, disabled),
                HintManager.shouldShow(ctx, HintManager.STEP_COUNT, seen, disabled),
            )
        }
        showHeroHint = hero
        showCalendarHint = calendar
        showStepHint = step
    }

    var filters by remember { mutableStateOf(loadFilterVisibility(ctx)) }
    var selection by remember {
        val sel = loadSelection(ctx)
        val hidden = (sel is Selection.Range && sel.range !in filters.ranges) ||
            (sel is Selection.Year && !filters.years) ||
            sel is Selection.Month
        mutableStateOf(if (hidden) Selection.Range(StepRange.TODAY) else sel)
    }
    var selectedDate by remember { mutableStateOf(today) }
    var pickedDay by remember { mutableStateOf<LocalDate?>(null) }
    val effDay = pickedDay?.takeIf { it != today }
    val viewSel = if (pickedDay == today) Selection.Range(StepRange.TODAY) else selection
    val isTodayView = pickedDay == today ||
        (pickedDay == null && selection == Selection.Range(StepRange.TODAY))
    var editSteps by remember { mutableStateOf(false) }
    var confirmLower by remember { mutableStateOf<Int?>(null) }
    var showFilterPicker by remember { mutableStateOf(false) }
    var dailyGoalHelp by rememberSaveable { mutableStateOf(false) }
    var version by remember { mutableIntStateOf(0) }
    var pendingEditSteps by remember { mutableStateOf<Int?>(null) }
    val jumpKey = remember { mutableIntStateOf(0) }
    val editable = pickedDay != null || selection == Selection.Range(StepRange.TODAY)

    val goalFlow = remember { AppPreferences.dailyGoalTargetFlow() }
    val goal by goalFlow.collectAsStateWithLifecycle(remember { AppPreferences.dailyGoalTarget })
    val hourlyFlow = remember { AppPreferences.hourlyBreakdownFlow() }
    val hourlyEnabled by hourlyFlow.collectAsStateWithLifecycle(remember { AppPreferences.hourlyBreakdown })
    val healthConnectReadFlow = remember { AppPreferences.healthConnectReadEnabledFlow() }
    val healthConnectReadEnabled by healthConnectReadFlow.collectAsStateWithLifecycle(AppPreferences.healthConnectReadEnabled)
    val healthConnectManager = remember(ctx) { HealthConnectManager(ctx) }
    var healthConnectHourlyRefreshVersion by remember { mutableIntStateOf(0) }
    val dayStartFlow = remember { AppPreferences.dayStartHourFlow() }
    val dayStartHour by dayStartFlow.collectAsStateWithLifecycle(remember { AppPreferences.dayStartHour })
    var chartView by remember { mutableStateOf(loadChartView(ctx)) }
    var chartLine by remember { mutableStateOf(loadChartLine(ctx)) }
    var chartRevealed by remember { mutableStateOf(false) }
    val hourlyMode = hourlyEnabled && chartView == ChartView.HOURLY

    val dayTotals = rememberRefreshed(version) { stepsByDay(ctx) }
    val years = remember(dayTotals) {
        dayTotals.filterValues { it > 0 }.keys.map { it.year }.distinct().sorted()
    }

    val goalMet = goal > 0 && steps >= goal
    val summaryBase = rememberRefreshed(selection, pickedDay, goalMet, version) {
        loadSummary(ctx, viewSel, effDay, steps)
    }
    val summary = if (isTodayView) summaryBase.copy(steps = steps) else summaryBase
    val dailyAvgMode = pickedDay == null &&
        selection != Selection.Range(StepRange.TODAY) &&
        selection != Selection.Range(StepRange.SEVEN) &&
        selection != Selection.Range(StepRange.WEEK)
    val chartBase = rememberRefreshed(pickedDay, selectedDate, selection, version) {
        when {
            dailyAvgMode -> loadWeekdayAverages(ctx, selection)
            pickedDay == null && selection == Selection.Range(StepRange.WEEK) -> loadChart(ctx, false, today, 0)
            else -> loadChart(ctx, effDay == null, selectedDate, 0)
        }
    }
    val chart = remember(chartBase, steps) {
        val i = chartBase.dates.indexOf(today)
        if (i < 0) chartBase
        else chartBase.copy(values = chartBase.values.toMutableList().also { it[i] = steps })
    }
    val monthlyAnchor = when (val sel = selection) {
        is Selection.Year -> YearMonth.of(sel.year, 12)
        is Selection.Month -> YearMonth.of(sel.year, sel.month)
        is Selection.Range -> YearMonth.from(pickedDay ?: selectedDate)
    }
    val monthlyAllTime = selection == Selection.Range(StepRange.ALL) && pickedDay == null
    val monthlyPast12 = !monthlyAllTime && selection !is Selection.Year && monthlyAnchor == YearMonth.from(today)
    val monthlyYear = if (monthlyPast12) today.year else monthlyAnchor.year
    val monthlyBase = remember(dayTotals, monthlyAllTime, monthlyPast12, monthlyYear, today, chartView) {
        if (chartView == ChartView.MONTHLY) buildMonthlyChart(ctx, dayTotals, monthlyPast12, monthlyAllTime, monthlyYear, today)
        else null
    }
    val monthlyValues = remember(monthlyBase, steps) { monthlyBase?.values(steps).orEmpty() }
    val monthlyHighlightMonth = pickedDay?.let(YearMonth::from) ?: when (val sel = selection) {
        is Selection.Month -> YearMonth.of(sel.year, sel.month)
        else -> null
    }
    val monthlyHighlightIndex = monthlyBase?.let { chart ->
        if (monthlyHighlightMonth != null) chart.months.indexOf(monthlyHighlightMonth)
        else chart.todayIndex
    }?.takeIf { it >= 0 }
    val minDate = remember { firstEntryDate(ctx) }
    val todayPct = if (goal > 0) (steps.toLong() * 100 / goal).toInt() else 0
    val baseHeat = remember(dayTotals, goal) {
        dayTotals.mapValues { (_, v) -> if (goal > 0) (v.toFloat() / goal).coerceAtMost(1f) else 0f }
    }
    val heat = remember(baseHeat, todayPct) {
        baseHeat + (today to (minOf(todayPct, 100) / 100f))
    }
    val baseLaps = remember(dayTotals, goal) {
        if (goal <= 0) emptyMap<LocalDate, Float>()
        else dayTotals.mapValues { it.value.toFloat() / goal }.filterValues { it >= 1f }
    }
    val lapDays = remember(baseLaps, todayPct) {
        if (todayPct >= 100) baseLaps + (today to todayPct / 100f) else baseLaps
    }
    val streakDays: Set<LocalDate> = remember(heat) {
        var d = if ((heat[today] ?: 0f) >= 1f) today else today.minusDays(1)
        val set = mutableSetOf<LocalDate>()
        while ((heat[d] ?: 0f) >= 1f) { set += d; d = d.minusDays(1) }
        if (set.size > 1) set else emptySet()
    }
    val streakCount = streakDays.size
    var lastStreak by remember { mutableStateOf(0) }
    LaunchedEffect(streakCount) { if (streakCount > 0) lastStreak = streakCount }

    var newMilestones by remember { mutableStateOf(hasUnseenMilestones(ctx)) }
    val baseTotal = remember { AppPreferences.baseTotalSteps }
    var crossingSeen by remember {
        mutableLongStateOf(Util.MILESTONES.lastOrNull { it <= baseTotal + steps } ?: 0L)
    }
    LaunchedEffect(steps) {
        val target = pendingEditSteps
        if (target != null && target == steps) {
            pendingEditSteps = null
            version++
        }
    }
    LaunchedEffect(steps, version) {
        val crossed = Util.MILESTONES.lastOrNull { it <= baseTotal + steps } ?: 0L
        if (crossed > crossingSeen) {
            crossingSeen = crossed
            newMilestones = hasUnseenMilestones(ctx)
        }
    }
    var wasPaused by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        if (wasPaused) version++
        newMilestones = hasUnseenMilestones(ctx)
        onPauseOrDispose { wasPaused = true }
    }
    val milestoneTarget = remember(newMilestones) {
        (if (newMilestones) singleUnseenMilestone(ctx) ?: 0L else 0L).toInt()
    }
    LaunchedEffect(steps) {
        delay(5_000)
        version++
    }
    var lastGoal by remember { mutableStateOf(goal) }
    LaunchedEffect(goal) { if (goal > 0) lastGoal = goal }
    val dayView = pickedDay != null || selection == Selection.Range(StepRange.TODAY)
    LaunchedEffect(hourlyEnabled, healthConnectReadEnabled, pickedDay, today) {
        val selectedHistoricalDay = pickedDay?.takeIf { it < today }
        if (hourlyEnabled && healthConnectReadEnabled && selectedHistoricalDay != null) {
            val date = selectedHistoricalDay.toString()
            try {
                val range = Util.labelBounds(date)
                val aggregate = withContext(Dispatchers.IO) {
                    val total = healthConnectManager.aggregateSteps(range.start, range.end)
                        .coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
                    val hourly = healthConnectManager.aggregateHourlySteps(range.start, range.end)
                    total to hourly
                }
                withContext(Dispatchers.IO) {
                    Database.getInstance(ctx).saveHealthConnectDay(date, aggregate.first, aggregate.second)
                }
                healthConnectHourlyRefreshVersion++
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Keep the last cached hourly result visible when Health Connect is temporarily unavailable.
            }
        }
    }

    var healthConnectHourlyAverage by remember { mutableStateOf<HourlyAverage?>(null) }
    LaunchedEffect(hourlyEnabled, healthConnectReadEnabled, dayView, viewSel) {
        if (hourlyEnabled && healthConnectReadEnabled && !dayView) {
            healthConnectHourlyAverage = null
            try {
                val range = withContext(Dispatchers.IO) { healthConnectHourlyRange(ctx, viewSel) }
                val buckets = withContext(Dispatchers.IO) {
                    healthConnectManager.aggregateHourlyStepsByDate(range.first, range.second)
                }
                healthConnectHourlyAverage = withContext(Dispatchers.IO) {
                    loadHourlyAverageFromHealthConnect(ctx, viewSel, buckets)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                healthConnectHourlyAverage = null
            }
        } else {
            healthConnectHourlyAverage = null
        }
    }
    val hourlyDayBase = rememberRefreshed(
        hourlyEnabled, dayView, pickedDay, selectedDate, version, dayStartHour, healthConnectHourlyRefreshVersion,
    ) {
        if (hourlyEnabled) loadHourlyDay(ctx, if (dayView) pickedDay ?: today else today, 0) else null
    }
    val hourlyDay = remember(hourlyDayBase, steps, hourlyMode, dayView, dayStartHour) {
        if (!hourlyMode) null
        else hourlyDayBase?.let { if (it.date == today.toString()) applyHourlyLive(it, steps, dayStartHour * Database.SLOT_MINUTES) else it }
    }
    val localHourlyAverageBase = rememberRefreshed(
        hourlyEnabled, dayView, selection, version, dayStartHour, healthConnectReadEnabled,
    ) {
        if (hourlyEnabled && !dayView && !healthConnectReadEnabled) loadHourlyAverage(ctx, viewSel) else null
    }
    val hourlyAverageBase = if (hourlyEnabled && !dayView && healthConnectReadEnabled) {
        healthConnectHourlyAverage
    } else {
        localHourlyAverageBase
    }
    var viewedDailyDate by remember { mutableStateOf<String?>(null) }
    SideEffect {
        val freshDay = hourlyDay?.takeIf { it.date == (pickedDay ?: today).toString() }
        when {
            dayView && freshDay != null -> viewedDailyDate = freshDay.date
            !dayView -> viewedDailyDate = null
        }
    }
    val holdDailyData = dayView && hourlyDay != null &&
        hourlyDay.date != (pickedDay ?: today).toString() &&
        viewedDailyDate != hourlyDay.date
    val heldAverage = remember { mutableStateOf<HourlyAverage?>(null) }
    SideEffect {
        if (!holdDailyData) heldAverage.value = null
        else if (heldAverage.value == null) heldAverage.value = hourlyAverageBase
    }
    val hourlyDayPartial = hourlyMode && dayView && !holdDailyData && hourlyDay?.partial == true
    val s = summary
    val ringBase = when {
        isTodayView -> steps
        pickedDay != null -> s.steps
        else -> s.avg ?: 0
    }
    val progress = if (goal > 0) ringBase.toFloat() / goal else 0f
    val heroReached = goal > 0 && progress >= 1f
    val heroAnim = remember { Animatable(progress.coerceIn(0f, 10f)) }
    LaunchedEffect(progress) {
        heroAnim.animateTo(
            progress.coerceIn(0f, 10f),
            spring(dampingRatio = 1f, stiffness = Spring.StiffnessLow),
        )
    }
    val dayHeaderFormat = remember { SimpleDateFormat(AppPreferences.dateFormatString, Locale.getDefault()) }
    fun dayHeader(d: LocalDate): String = formatDayHeader(d, dayHeaderFormat)
    val ranges = StepRange.entries.filter { it in filters.ranges }.map<StepRange, Pair<Selection?, String>> {
        Selection.Range(it) to stringResource(it.label)
    } + (if (filters.years) years.map { Selection.Year(it) to it.toString() } else emptyList())

    val rangesLive by rememberUpdatedState(ranges)

    val toast = LocalToast.current

    fun applyEdit(n: Int) {
        val day = effDay
        if (day == null) {
            onUpdateSteps(n)
            if (n != steps) {
                pendingEditSteps = n
                version++
            }
        } else scope.launch {
            withContext(Dispatchers.IO) {
                val db = Database.getInstance(ctx)
                val previous = dayTotals[day] ?: 0
                db.addEntry(day.toString(), n)
                val delta = n - previous
                if (delta != 0 && db.hasSlots(day.toString())) db.addAdjust(day.toString(), 24 * 60, delta)
            }
            version++
        }
        toast.show(ctx.getString(R.string.steps_updated), ToastKind.SUCCESS)
    }

    fun scrollToFold(fast: Boolean = false) {
        scope.launch {
            scroll.animateScrollTo(
                filterRowHeight,
                tween(if (fast) 250 else 850, easing = FastOutSlowInEasing)
            )
        }
    }

    fun jumpToToday() {
        selection = Selection.Range(StepRange.TODAY)
        saveSelection(ctx, selection)
        pickedDay = null
        selectedDate = today
        jumpKey.intValue++
        scrollToFold()
    }

    fun selectFilter(sel: Selection) {
        selection = sel
        pickedDay = null
        selectedDate = today
        saveSelection(ctx, sel)
    }

    fun moveFilter(dir: Int) {
        val list = rangesLive
        val i = list.indexOfFirst { it.first == selection }
        val sel = if (i >= 0) list[(i + dir).coerceIn(0, list.size - 1)].first
        else (list.firstOrNull { it.first == loadSavedRange(ctx) } ?: list.first()).first
        selectFilter(sel ?: return)
    }

    var swipeStepped by remember { mutableStateOf(false) }
    var countAccepted by remember { mutableStateOf<Pair<String, Int>?>(null) }
    val countKey = pickedDay?.toString() ?: selection.toString()
    val accepted = countAccepted
    val countLanded = accepted?.first == countKey && accepted.second != s.steps
    if (accepted == null || accepted.first != countKey || accepted.second != s.steps) {
        countAccepted = countKey to s.steps
    }
    SideEffect { if (countLanded) swipeStepped = false }

    fun enterDayMode() {
        val t = Util.logicalToday()
        val prev = t.minusDays(1)
        if (prev < minOf(minDate, t)) return
        selectedDate = prev
        pickedDay = prev
        swipeStepped = true
    }

    fun exitDayMode() {
        selection = Selection.Range(StepRange.TODAY)
        pickedDay = null
        selectedDate = today
        moveFilter(+1)
    }

    fun stepDay(dir: Int) {
        val cur = pickedDay ?: return
        val t = Util.logicalToday()
        val lower = minOf(minDate, t)
        if (lower > t) return
        if (cur == t && dir > 0) {
            exitDayMode()
            return
        }
        val next = cur.plusDays(dir.toLong()).coerceIn(lower, t)
        if (next == cur) return
        pickedDay = next
        selectedDate = next
        swipeStepped = true
    }

    fun stepMonth(dir: Int) {
        val cur = selection as? Selection.Month ?: return
        val (y, m) = cur
        val t = Util.logicalToday()
        val next = YearMonth.of(y, m).plusMonths(dir.toLong())
        val todayMonth = YearMonth.from(t)
        if (next.isAfter(todayMonth) || next.isBefore(YearMonth.from(minOf(minDate, t)))) return
        selection = Selection.Month(next.year, next.monthValue)
        selectedDate = next.atDay(1)
        swipeStepped = true
    }

    fun moveSelection(dir: Int) {
        when {
            pickedDay != null -> stepDay(dir)
            selection is Selection.Month -> stepMonth(dir)
            dir < 0 && selection == Selection.Range(StepRange.TODAY) -> enterDayMode()
            else -> moveFilter(dir)
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(StepsyTheme.colors.background)
            .onGloballyPositioned {
                rootOrigin.value = it.positionInRoot()
                rootSize.value = it.size
            },
    ) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            TopBar(
                onOpen = onOpen,
                showToday = when {
                    pickedDay == today -> false
                    pickedDay != null -> true
                    else -> selection != Selection.Range(StepRange.TODAY)
                },
                onToday = ::jumpToToday,
                newMilestones = newMilestones,
                milestoneTarget = milestoneTarget,
            )

            AnimatedVisibility(
                visible = stepsBlocked,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) { StepsOffStrip(onFixSteps) }

            Column(
                Modifier
                    .weight(1f)
                    .onGloballyPositioned { scrollViewportTop.value = it.positionInRoot().y }
                    .graphicsLayer { alpha = if (filterRowApplied) 1f else 0f }
                    .verticalScroll(scroll)
                    .padding(horizontal = 16.dp)
            ) {
                PillSelector(
                    options = ranges,
                    selected = when {
                        pickedDay == null -> selection
                        pickedDay == today -> Selection.Range(StepRange.TODAY)
                        else -> null
                    },
                    onLongClick = { showFilterPicker = true },
                    onSelect = { sel -> if (sel != null) selectFilter(sel) },
                    modifier = Modifier.onSizeChanged { filterRowHeight = it.height },
                )

                Column(
                    Modifier.fillMaxWidth()
                        .padding(bottom = 20.dp)
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val slop = viewConfiguration.touchSlop
                                var totalX = 0f
                                var totalY = 0f
                                var claimed = false
                                var dragX = 0f
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (change.isConsumed) break
                                    val delta = change.positionChange()
                                    totalX += delta.x
                                    totalY += delta.y
                                    when {
                                        claimed -> {
                                            dragX += delta.x
                                            change.consume()
                                        }
                                        abs(totalX) >= slop && abs(totalX) > abs(totalY) -> {
                                            claimed = true
                                            dragX = totalX
                                            change.consume()
                                        }
                                        abs(totalY) >= slop && abs(totalY) >= abs(totalX) -> break
                                    }
                                    if (!change.pressed) break
                                }
                                if (claimed) {
                                    when {
                                        dragX <= -72.dp.toPx() -> moveSelection(+1)
                                        dragX >= 72.dp.toPx() -> moveSelection(-1)
                                    }
                                }
                            }
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.fillMaxWidth().height(30.dp), contentAlignment = Alignment.Center) {
                        FilterBarCaret(
                            visible = filterRowHidden,
                            onClick = {
                                scope.launch {
                                    scroll.animateScrollTo(
                                        0,
                                        tween(850, easing = FastOutSlowInEasing)
                                    )
                                }
                            },
                        )
                    }

                    AnimatedContent(
                        targetState = selection,
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.TopCenter,
                        transitionSpec = {
                            val from = rangesLive.indexOfFirst { it.first == initialState }
                            val to = rangesLive.indexOfFirst { it.first == targetState }
                            val mi = monthIndex(initialState); val mt = monthIndex(targetState)
                            val dir = when {
                                mi != null && mt != null -> if (mt < mi) -1 else 1
                                from >= 0 && to >= 0 && to < from -> -1
                                else -> 1
                            }
                            (slideInHorizontally(tween(300, easing = FastOutSlowInEasing)) { dir * it } + fadeIn(tween(200)))
                                .togetherWith(
                                    slideOutHorizontally(tween(300, easing = FastOutSlowInEasing)) { -dir * it } + fadeOut(tween(180)),
                                ) using SizeTransform(clip = false)
                        },
                        label = "heroPage",
                    ) { sel ->
                        val mult = goalMultiplier(ringBase, goal)
                        val showGoalDays = !dayView
                        val live = sel == selection
                        var goalDaysLive by remember { mutableStateOf(showGoalDays) }
                        if (live) goalDaysLive = showGoalDays
                        var goalDaysShown by remember { mutableStateOf(s.goalDays) }
                        if (goalDaysLive) goalDaysShown = s.goalDays
                        var multShown by remember { mutableStateOf("") }
                        if (mult != null) multShown = mult
                        var multLive by remember { mutableStateOf(mult != null) }
                        if (live) multLive = mult != null
                        var lapShown by remember {
                            mutableStateOf(if (goal > 0) (ringBase.toFloat() / goal).toInt().coerceAtLeast(0) else 0)
                        }
                        if (live && goal > 0) lapShown = (ringBase.toFloat() / goal).toInt().coerceAtLeast(0)
                        var headerShown by remember { mutableStateOf("") }
                        val day = pickedDay
                        if (live) headerShown = when {
                            day == today -> ctx.getString(R.string.label_today)
                            day != null -> dayHeader(day)
                            else -> s.header
                        }

                        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.fillMaxWidth()) {
                                Text(
                                    headerShown.uppercase(),
                                    modifier = Modifier.align(Alignment.Center)
                                        .padding(bottom = 6.dp),
                                    fontSize = 12.sp,
                                    letterSpacing = 2.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = StepsyTheme.colors.accent
                                )
                            }
                            CountText(
                                s.steps,
                                Util::formatSteps,
                                TextStyle(
                                    fontSize = 56.sp,
                                    lineHeight = 60.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = Chivo,
                                    fontFeatureSettings = "tnum",
                                    color = MaterialTheme.colorScheme.onSurface
                                ),
                                Modifier
                                    .onGloballyPositioned {
                                        if (live) {
                                            val pos = it.positionInRoot()
                                            val size = it.size
                                            val base = Rect(
                                                pos.x,
                                                pos.y + scroll.value,
                                                pos.x + size.width,
                                                pos.y + size.height + scroll.value,
                                            )
                                            if (base != stepCountRect.value) stepCountRect.value = base
                                        }
                                    }
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable(enabled = editable) {
                                        editSteps = true
                                    },
                                duration = if (swipeStepped) 0 else CountTextDefaultDuration,
                            )
                            Text(
                                ctx.resources.getQuantityString(R.plurals.steps_word, s.steps).uppercase(),
                                fontSize = 12.sp, letterSpacing = 2.sp,
                                fontWeight = FontWeight.SemiBold, color = StepsyTheme.colors.accent,
                                modifier = Modifier.offset(y = (-2).dp),
                            )
                            if (goal > 0) {
                                HeroBar(heroAnim.asState(), Modifier.padding(top = 18.dp, bottom = 8.dp))
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.weight(1f)) {
                                        androidx.compose.animation.AnimatedVisibility(goalDaysLive, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                                            Text(ctx.resources.getQuantityString(R.plurals.goal_reached_times, goalDaysShown, goalDaysShown),
                                                fontSize = 14.sp, color = StepsyTheme.colors.accent)
                                        }
                                    }
                                    androidx.compose.animation.AnimatedVisibility(multLive, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                                        val lapColor = lapOf(lapPalette(), lapShown)
                                        Text(multShown, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold, color = lapColor,
                                            modifier = Modifier.clip(CircleShape).background(lapColor.copy(alpha = 0.15f))
                                                .padding(horizontal = 5.dp, vertical = 0.dp))
                                    }
                                }
                            }
                            Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                val accent = StepsyTheme.colors.accent
                                StatPill(
                                    R.drawable.ic_distance, s.steps,
                                    { st -> ctx.getString(R.string.distance_today, Util.stepsToDistance(st), Util.distanceUnit()) },
                                    accent, glow = heroReached,
                                )
                                AnimatedContent(
                                    dayView,
                                    transitionSpec = {
                                        (fadeIn(tween(180)) togetherWith fadeOut(tween(180))) using SizeTransform(clip = false)
                                    },
                                    contentAlignment = Alignment.Center,
                                    label = "pill2",
                                ) { day ->
                                    if (day) StatPill(
                                        R.drawable.ic_calories, s.steps,
                                        { st -> ctx.getString(R.string.calories, Util.formatKcal(Util.stepsToCalories(st), ctx)) },
                                        accent, glow = heroReached,
                                    )
                                    else StatPill(
                                        R.drawable.ic_steps, s.avg ?: 0,
                                        { st -> ctx.getString(R.string.avg_per_day_pill, Util.formatSteps(st)) },
                                        accent, glow = heroReached,
                                    )
                                }
                            }
                            val showStreak = goal > 0 && isTodayView && streakCount > 1
                            val accent = StepsyTheme.colors.accent
                            val accentBright = StepsyTheme.colors.accentBright
                            val onAccent = StepsyTheme.colors.onAccent
                            val c = StepsyTheme.colors
                            val shownGoal = if (goal > 0) goal else lastGoal
                            AnimatedVisibility(
                                visible = goal > 0,
                                enter = fadeIn() + expandVertically(),
                                exit = fadeOut() + shrinkVertically(),
                            ) {
                                Row(
                                    Modifier
                                        .padding(top = 8.dp)
                                        .clip(CircleShape)
                                        .background(if (c.flat) Color.Transparent else c.muted)
                                        .then(if (c.flat) Modifier.border(1.dp, c.pillOutline, CircleShape) else Modifier)
                                        .combinedClickable(
                                            role = Role.Button,
                                            onClick = {
                                                ctx.startActivity(Intent(ctx, DailyGoalsActivity::class.java))
                                            },
                                            onLongClick = { dailyGoalHelp = true },
                                        )
                                        .padding(4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(
                                        Modifier.padding(start = 10.dp, end = 8.dp, top = 5.dp, bottom = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            painterResource(R.drawable.ic_target), null, tint = accent,
                                            modifier = Modifier.padding(end = 8.dp).size(20.dp),
                                        )
                                        Text(
                                            pluralStringResource(
                                                R.plurals.steps_formatted, shownGoal, Util.formatSteps(shownGoal),
                                            ),
                                            fontSize = 16.sp, fontWeight = FontWeight.Medium, color = accent,
                                        )
                                        Icon(
                                            painterResource(R.drawable.ic_chevron_right), null,
                                            tint = accent.copy(alpha = 0.5f),
                                            modifier = Modifier.padding(start = 2.dp).size(16.dp),
                                        )
                                    }

                                    AnimatedVisibility(
                                        visible = showStreak,
                                        enter = scaleIn(tween(STREAK_ENTER_MS), initialScale = 0.5f) +
                                                expandHorizontally(
                                                    tween(STREAK_PILL_LAYOUT_MS),
                                                    expandFrom = Alignment.Start,
                                                ),
                                        exit = scaleOut(tween(STREAK_EXIT_MS), targetScale = 0.5f) +
                                                shrinkHorizontally(
                                                    tween(
                                                        durationMillis = STREAK_PILL_LAYOUT_MS,
                                                        delayMillis = STREAK_EXIT_MS - STREAK_PILL_LAYOUT_MS,
                                                    ),
                                                    shrinkTowards = Alignment.Start,
                                                ),
                                    ) {
                                        val days = if (streakCount > 1) streakCount else lastStreak
                                        val description = pluralStringResource(
                                            R.plurals.streak_segment_description, days, days,
                                        )
                                        Row(
                                            Modifier
                                                .clearAndSetSemantics { contentDescription = description }
                                                .clip(CircleShape)
                                                .background(accentBright)
                                                .padding(start = 8.dp, end = 12.dp, top = 5.dp, bottom = 5.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            AnimatedContent(
                                                targetState = heroReached,
                                                modifier = Modifier.padding(end = 5.dp),
                                                transitionSpec = {
                                                    (fadeIn() + scaleIn(initialScale = 0.4f)) togetherWith
                                                            (fadeOut() + scaleOut(targetScale = 0.4f))
                                                },
                                                contentAlignment = Alignment.Center,
                                                label = "streakStar",
                                            ) { reached ->
                                                Icon(
                                                    painterResource(
                                                        if (reached) R.drawable.ic_star_filled else R.drawable.ic_star,
                                                    ),
                                                    null,
                                                    tint = onAccent,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            }
                                            Text(
                                                pluralStringResource(R.plurals.days_with_count, days, days),
                                                fontSize = 16.sp, fontWeight = FontWeight.Bold, color = onAccent,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                val partialExtra by animateDpAsState(
                    if (hourlyDayPartial) 38.dp else 0.dp,
                    tween(250, easing = FastOutSlowInEasing),
                    label = "partialPanel",
                )
                var chartPillWidth by remember { mutableIntStateOf(0) }
                val chartControlsDensity = LocalDensity.current
                val chartToggleState = remember { MutableTransitionState(hourlyMode) }
                chartToggleState.targetState = hourlyMode
                val chartControlsSettled =
                    chartToggleState.currentState == chartToggleState.targetState
                Panel(
                    Modifier.height(300.dp + partialExtra)
                ) {
                    Layout(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = chartControlsPadding, end = chartControlsPadding, bottom = 4.dp),
                        content = {
                            PillSelector(
                                options = buildList {
                                    if (hourlyEnabled) add(ChartView.HOURLY to stringResource(R.string.chart_view_hourly))
                                    add(ChartView.DAILY to stringResource(R.string.chart_view_daily))
                                    add(ChartView.MONTHLY to stringResource(R.string.chart_view_monthly))
                                },
                                selected = if (!hourlyEnabled && chartView == ChartView.HOURLY) ChartView.DAILY else chartView,
                                onSelect = { chosen ->
                                    chartView = chosen
                                    saveChartView(ctx, chosen)
                                },
                                chipPadding = PaddingValues(horizontal = 16.dp, vertical = 3.dp),
                                modifier = if (chartPillWidth > 0) {
                                    Modifier.width(with(chartControlsDensity) { chartPillWidth.toDp() })
                                } else {
                                    Modifier.fillMaxWidth()
                                },
                                onContentWidthChanged = { chartPillWidth = it },
                                autoScroll = chartControlsSettled,
                            )
                            androidx.compose.animation.AnimatedVisibility(
                                visibleState = chartToggleState,
                                enter = scaleIn(initialScale = 0.5f) + fadeIn() +
                                    expandHorizontally(
                                        tween(250, easing = FastOutSlowInEasing),
                                        expandFrom = Alignment.End,
                                    ),
                                exit = scaleOut(targetScale = 0.5f) + fadeOut() +
                                    shrinkHorizontally(
                                        tween(220, easing = FastOutSlowInEasing),
                                        shrinkTowards = Alignment.End,
                                    ),
                            ) {
                                Row(
                                    Modifier.padding(start = chartToggleGap),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    ChartModeToggle(
                                        line = chartLine,
                                        onToggle = {
                                            chartLine = !chartLine
                                            saveChartLine(ctx, chartLine)
                                        },
                                    )
                                }
                            }
                        },
                    ) { measurables, constraints ->
                        val rowWidth = constraints.maxWidth
                        val toggle = measurables.getOrNull(1)?.measure(Constraints(maxWidth = rowWidth))
                        val toggleWidth = toggle?.width ?: 0
                        val toggleHeight = toggle?.height ?: 0
                        val basePillWidth = if (chartPillWidth > 0) {
                            minOf(chartPillWidth, rowWidth)
                        } else {
                            rowWidth
                        }
                        val pillLeft = (rowWidth - basePillWidth) / 2
                        val pillMaxWidth = (rowWidth - toggleWidth - pillLeft).coerceAtLeast(0)
                        val pill = measurables[0].measure(Constraints(maxWidth = pillMaxWidth))
                        val height = maxOf(pill.height, toggleHeight)
                        layout(rowWidth, height) {
                            pill.place(
                                x = pillLeft,
                                y = (height - pill.height) / 2,
                            )
                            if (toggle != null) {
                                toggle.place(
                                    x = rowWidth - toggle.width,
                                    y = (height - toggle.height) / 2,
                                )
                            }
                        }
                    }
                    var showHourlyInfo by remember { mutableStateOf(false) }
                    val average = hourlyAverageBase
                    val showHelp = hourlyMode && !dayView && average != null && average.excluded > 0
                    if (hourlyMode) {
                        val baseTitle = if (dayView) {
                            if ((pickedDay ?: today) == today) stringResource(R.string.label_today)
                            else dayHeader(pickedDay ?: today)
                        } else stringResource(R.string.hourly_average_title)
                        val title = if (!dayView && average != null && average.excluded > 0) {
                            baseTitle + " " + stringResource(
                                R.string.hourly_average_days, average.included,
                                pluralStringResource(R.plurals.days_with_count, average.days, average.days),
                            )
                        } else baseTitle
                        Row(
                            Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 8.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(title, fontSize = 13.sp, color = StepsyTheme.colors.accent)
                            if (showHelp) {
                                Spacer(Modifier.width(8.dp))
                                HelpChip(
                                    stringResource(R.string.hourly_average_title),
                                    onClick = { showHourlyInfo = true },
                                )
                            }
                        }
                    } else if (chartView == ChartView.MONTHLY) {
                        Text(
                            text = monthlyBase?.header.orEmpty(),
                            fontSize = 13.sp, textAlign = TextAlign.Center,
                            color = StepsyTheme.colors.accent,
                            modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 8.dp),
                        )
                    } else {
                        var chartLabelShown by remember { mutableStateOf("") }
                        if (chart.weekdayAverages || !chart.past7 || effDay == null) {
                            chartLabelShown = when {
                                chart.weekdayAverages || effDay != null -> "${chart.header} · ${chart.range}"
                                else -> chart.header
                            }
                        }
                        Text(
                            text = chartLabelShown,
                            fontSize = 13.sp, textAlign = TextAlign.Center,
                            color = StepsyTheme.colors.accent,
                            modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 8.dp),
                        )
                    }
                    when {
                        hourlyMode -> {
                            val day = hourlyDay
                            val avg = if (dayView && !holdDailyData) null
                                else average ?: heldAverage.value
                            val d = when {
                                dayView && !holdDailyData -> day?.takeUnless { it.beforeEra }
                                avg == null -> day?.takeIf { it.hasData }
                                else -> null
                            }
                            val avgEmpty = !dayView && average != null && average.included == 0
                            val includesToday = when (val sel = viewSel) {
                                is Selection.Year -> sel.year == today.year
                                is Selection.Month -> sel.year == today.year && sel.month == today.monthValue
                                else -> true
                            }
                            val pts = d?.points ?: avg?.points ?: emptyList()
                            when {
                                d == null && dayView && (!holdDailyData || avg == null) -> {
                                    MutedChartLine(
                                        stringResource(R.string.hourly_no_data_day),
                                        Modifier.fillMaxWidth().weight(1f),
                                    )
                                }
                                d == null && avg == null -> {}
                                d == null && avgEmpty -> {
                                    MutedChartLine(
                                        stringResource(R.string.hourly_average_empty),
                                        Modifier.fillMaxWidth().weight(1f),
                                    )
                                }
                                !chartLine -> DayBarChart(
                                    points = pts,
                                    adjustments = d?.adjustments ?: emptyList(),
                                    currentHour = d?.takeIf { it.date == today.toString() }?.let { it.endMinute / 60 },
                                    dayShiftMinutes = dayStartHour * Database.SLOT_MINUTES,
                                    resetKey = d?.date ?: viewSel,
                                    revealInstant = chartRevealed,
                                    onReveal = { chartRevealed = true },
                                    modifier = Modifier.fillMaxWidth().weight(1f),
                                )
                                else -> DayLineChart(
                                    points = pts,
                                    adjustments = d?.adjustments ?: emptyList(),
                                    startMinute = d?.startMinute ?: 0,
                                    endMinute = d?.endMinute ?: 24 * 60,
                                    total = d?.total ?: avg?.points?.lastOrNull()?.value ?: 0,
                                    goal = if (d != null && goal > 0) goal else 0,
                                    partial = d?.partial ?: false,
                                    untimed = d?.untimed ?: 0,
                                    todayPoints = if (d == null && includesToday) hourlyDay
                                        ?.takeIf { it.hasData && it.date == today.toString() }?.points
                                        ?: emptyList() else emptyList(),
                                    dayShiftMinutes = dayStartHour * Database.SLOT_MINUTES,
                                    resetKey = d?.date ?: viewSel,
                                    revealInstant = chartRevealed,
                                    onReveal = { chartRevealed = true },
                                    modifier = Modifier.fillMaxWidth().weight(1f),
                                )
                            }
                        }
                        chartView == ChartView.MONTHLY -> monthlyBase?.let { monthly ->
                            StepsBarChart(
                                values = monthlyValues,
                                labels = monthly.labels,
                                goal = if (goal > 0) goal else 0,
                                selectedIndex = monthlyHighlightIndex?.takeIf { monthlyHighlightMonth != null },
                                boldIndex = monthlyHighlightIndex,
                                onBarClick = { i ->
                                    monthly.months.getOrNull(i)?.let { month ->
                                        if (!month.isAfter(YearMonth.from(today))) {
                                            selection = Selection.Month(month.year, month.monthValue)
                                            pickedDay = null
                                            selectedDate = month.atDay(1)
                                            scrollToFold(fast = true)
                                        }
                                    }
                                },
                                revealInstant = chartRevealed,
                                onReveal = { chartRevealed = true },
                                modifier = Modifier.fillMaxWidth().weight(1f),
                            )
                        }
                        else -> StepsBarChart(
                            values = chart.values, labels = chart.labels,
                            goal = if (goal > 0) goal else 0,
                            selectedIndex = pickedDay?.let { chart.dates.indexOf(it) }?.takeIf { it >= 0 },
                            boldIndex = if (dayView) chart.dates.indexOf(pickedDay ?: today).takeIf { it >= 0 } else null,
                            revealInstant = chartRevealed,
                            onReveal = { chartRevealed = true },
                            onBarClick = { i ->
                                chart.dates.getOrNull(i)?.let { d ->
                                    if (!d.isAfter(today)) {
                                        selectedDate = d; pickedDay = d
                                        scrollToFold(fast = true)
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth().weight(1f),
                        )
                    }
                    if (showHourlyInfo && average != null) {
                        StepsyDialog(
                            title = stringResource(R.string.hourly_average_title),
                            onDismiss = { showHourlyInfo = false },
                            confirmText = stringResource(android.R.string.ok),
                            onConfirm = { showHourlyInfo = false },
                            dismissText = null,
                        ) {
                            if (average.included == 0) {
                                Text(
                                    stringResource(
                                        R.string.hourly_average_empty_message,
                                        pluralStringResource(R.plurals.days_with_count, average.days, average.days),
                                    ),
                                )
                            } else {
                                Text(stringResource(R.string.hourly_average_message, average.included, average.days))
                            }
                        }
                    }
                }

                Panel(Modifier.padding(top = 16.dp)) {
                    MonthCalendar(
                        selected = selectedDate, minDate = minDate, maxDate = today,
                        firstDay = calToDow(AppPreferences.firstDayOfWeek), heat = heat, laps = lapDays,
                        streak = streakDays,
                        onSelect = {
                            selectedDate = it
                            pickedDay = it
                        },
                        onMonthClick = { y, m ->
                            selection = Selection.Month(y, m)
                            pickedDay = null
                            selectedDate = LocalDate.of(y, m, 1)
                            scrollToFold()
                        },
                        onTitlePositioned = {
                            val pos = it.positionInRoot()
                            val size = it.size
                            val base = Rect(
                                pos.x,
                                pos.y + scroll.value,
                                pos.x + size.width,
                                pos.y + size.height + scroll.value,
                            )
                            if (base != calendarTitleRect.value) calendarTitleRect.value = base
                        },
                    )
                }
                Spacer(Modifier.navigationBarsPadding().height(12.dp))
            }
        }

        AnimatedVisibility(
            fabShown.value,
            Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(16.dp),
            enter = if (paused) fadeIn() else scaleIn(initialScale = 0.5f) + fadeIn(),
            exit = if (paused) fadeOut() else scaleOut(targetScale = 0.5f) + fadeOut(),
        ) {
            PauseFab(paused, fabPulse, onTogglePause, onPauseOptions)
        }

        HintChipOverlay(
            rootOrigin = rootOrigin,
            rootSize = rootSize,
            scrollViewportTop = scrollViewportTop,
            calendarTitleRect = calendarTitleRect,
            stepCountRect = stepCountRect,
            showHero = showHeroHint,
            showCalendar = showCalendarHint,
            showStep = showStepHint && editable,
            heroJitter = heroHintJitter,
            calendarJitter = calendarHintJitter,
            stepJitter = stepHintJitter,
            scrollOffset = { scroll.value },
            heroDescription = stringResource(R.string.hint_title) + ": " +
                stringResource(R.string.hint_hero_swipe_message),
            calendarDescription = stringResource(R.string.hint_title) + ": " +
                stringResource(R.string.hint_calendar_month_message),
            stepDescription = stringResource(R.string.hint_title) + ": " +
                stringResource(R.string.hint_step_count_message),
            onHeroClick = {
                showHeroHint = false
                heroHintDialog = true
                scope.launch(Dispatchers.IO) { HintManager.markSeen(HintManager.HERO_SWIPE) }
            },
            onCalendarClick = {
                showCalendarHint = false
                calendarHintDialog = true
                scope.launch(Dispatchers.IO) { HintManager.markSeen(HintManager.CALENDAR_MONTH) }
            },
            onStepClick = {
                showStepHint = false
                stepHintDialog = true
                scope.launch(Dispatchers.IO) { HintManager.markSeen(HintManager.STEP_COUNT) }
            },
        )
    }

    if (editSteps) {
        val dialogDate = if (selectedDate == today) {
            stringResource(R.string.label_today)
        } else {
            selectedDate.toString()
        }
        NumberInputDialog(
            stringResource(R.string.edit_step_count_for_date, stringResource(R.string.edit_step_count), dialogDate),
            s.steps.toString(),
            onConfirm = { input ->
                editSteps = false
                val n = input.toIntOrNull()
                when { n == null -> toast.show(ctx.getString(R.string.invalid_step_count), ToastKind.ERROR); n < s.steps -> confirmLower = n; else -> applyEdit(n) }
            }, onDismiss = { editSteps = false })
    }
    confirmLower?.let { n ->
        MessageDialog(
            stringResource(R.string.confirm_decrease_title),
            stringResource(R.string.confirm_decrease_message),
            onConfirm = { confirmLower = null; applyEdit(n) },
            onDismiss = { confirmLower = null },
        )
    }
    if (dailyGoalHelp) DailyGoalHelpDialog(onDismiss = { dailyGoalHelp = false })

    val hideAllHintsNow = {
        showHeroHint = false
        showCalendarHint = false
        showStepHint = false
        scope.launch(Dispatchers.IO) { HintManager.hideAll() }
    }
    if (heroHintDialog) {
        HeroHintDialog(
            today = today,
            onDismiss = { heroHintDialog = false },
            onConfirm = { hideAll ->
                heroHintDialog = false
                if (hideAll) hideAllHintsNow()
            },
        )
    }
    if (calendarHintDialog) {
        CalendarHintDialog(
            today = today,
            onDismiss = { calendarHintDialog = false },
            onConfirm = { hideAll ->
                calendarHintDialog = false
                if (hideAll) hideAllHintsNow()
            },
        )
    }
    if (stepHintDialog) {
        StepHintDialog(
            today = today,
            minDate = minDate,
            dayTotals = dayTotals,
            steps = steps,
            goal = goal,
            onDismiss = { stepHintDialog = false },
            onConfirm = { hideAll ->
                stepHintDialog = false
                if (hideAll) hideAllHintsNow()
            },
        )
    }

    if (showFilterPicker) {
        FilterPickerDialog(
            filters,
            onApply = { nf ->
                showFilterPicker = false
                if (nf != filters) {
                    filters = nf
                    saveFilterVisibility(ctx, nf)
                    val sel = selection
                    val hidden = (sel is Selection.Year && !nf.years) ||
                        (sel is Selection.Range && sel.range !in nf.ranges)
                    if (hidden) {
                        selection = Selection.Range(StepRange.TODAY)
                        saveSelection(ctx, selection)
                    }
                }
            },
            onDismiss = { showFilterPicker = false },
        )
    }
}

@Composable
private fun MutedChartLine(text: String, modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Text(
            text, fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.Center,
            color = StepsyTheme.colors.accent,
            modifier = Modifier.padding(horizontal = 12.dp),
            style = LocalTextStyle.current.copy(
                lineBreak = LineBreak(
                    strictness = LineBreak.Strictness.Default,
                    wordBreak = LineBreak.WordBreak.Default,
                    strategy = LineBreak.Strategy.Balanced,
                ),
            ),
        )
    }
}

@Composable
private fun ChartModeToggle(line: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    val c = StepsyTheme.colors
    val description = stringResource(
        if (line) R.string.hourly_view_bars else R.string.hourly_view_chart,
    )
    Box(
        modifier
            .size(chartToggleSize)
            .clip(CircleShape)
            .background(if (c.flat) Color.Transparent else c.muted)
            .then(if (c.outlined) Modifier.border(1.dp, c.controlOutline, CircleShape) else Modifier)
            .semantics { contentDescription = description }
            .clickable(role = Role.Button, onClick = onToggle),
        contentAlignment = Alignment.Center,
    ) {
        Crossfade(line, animationSpec = tween(200), label = "chartToggleIcon") { showLine ->
            Icon(
                painterResource(if (showLine) R.drawable.ic_chart_bar else R.drawable.ic_chart_line),
                contentDescription = null,
                tint = c.accent,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun HeroHintDialog(
    today: LocalDate,
    onDismiss: () -> Unit,
    onConfirm: (Boolean) -> Unit,
) {
    var hideAllHints by rememberSaveable { mutableStateOf(false) }
    val dayHeaderFormat = remember { SimpleDateFormat(AppPreferences.dateFormatString, Locale.getDefault()) }
    StepsyDialog(
        title = stringResource(R.string.hint_title),
        onDismiss = onDismiss,
        confirmText = stringResource(android.R.string.ok),
        onConfirm = { onConfirm(hideAllHints) },
        dismissText = null,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
        ) {
            HintSwipePreview(
                todayLabel = stringResource(R.string.label_today),
                past7Label = stringResource(R.string.header_7d),
                yesterdayLabel = formatDayHeader(today.minusDays(1), dayHeaderFormat),
                twoDaysAgoLabel = formatDayHeader(today.minusDays(2), dayHeaderFormat),
            )
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.hint_hero_swipe_message))
            HideAllHintsOption(hideAllHints) { hideAllHints = it }
        }
    }
}

@Composable
private fun CalendarHintDialog(
    today: LocalDate,
    onDismiss: () -> Unit,
    onConfirm: (Boolean) -> Unit,
) {
    var hideAllHints by rememberSaveable { mutableStateOf(false) }
    val month = YearMonth.from(today)
    val previous = month.minusMonths(1)
    val twoMonthsAgo = month.minusMonths(2)
    StepsyDialog(
        title = stringResource(R.string.hint_title),
        onDismiss = onDismiss,
        confirmText = stringResource(android.R.string.ok),
        onConfirm = { onConfirm(hideAllHints) },
        dismissText = null,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
        ) {
            HintMonthSwipePreview(
                currentMonthLabel = monthTitle(month.year, month.monthValue),
                previousMonthLabel = monthTitle(previous.year, previous.monthValue),
                twoMonthsAgoLabel = monthTitle(twoMonthsAgo.year, twoMonthsAgo.monthValue),
            )
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.hint_calendar_month_message))
            HideAllHintsOption(hideAllHints) { hideAllHints = it }
        }
    }
}

@Composable
private fun StepHintDialog(
    today: LocalDate,
    minDate: LocalDate,
    dayTotals: Map<LocalDate, Int>,
    steps: Int,
    goal: Int,
    onDismiss: () -> Unit,
    onConfirm: (Boolean) -> Unit,
) {
    var hideAllHints by rememberSaveable { mutableStateOf(false) }
    val dayHeaderFormat = remember { SimpleDateFormat(AppPreferences.dateFormatString, Locale.getDefault()) }
    StepsyDialog(
        title = stringResource(R.string.hint_title),
        onDismiss = onDismiss,
        confirmText = stringResource(android.R.string.ok),
        onConfirm = { onConfirm(hideAllHints) },
        dismissText = null,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
        ) {
            val yesterday = today.minusDays(1)
            val previewPreviousSteps = remember {
                if (minDate < today) dayTotals[yesterday] ?: 0 else Random.nextInt(500, 15001)
            }
            val editTitle = stringResource(R.string.edit_step_count)
            val todayBarProgress = if (goal > 0) steps.toFloat() / goal else null
            val previousBarProgress = if (goal > 0) previewPreviousSteps.toFloat() / goal else null
            HintStepCountPreview(
                todayLabel = stringResource(R.string.label_today),
                todayStepsLabel = pluralStringResource(R.plurals.steps_word, steps),
                todayCountText = Util.formatSteps(steps),
                todayDialogTitle = stringResource(
                    R.string.edit_step_count_for_date,
                    editTitle,
                    stringResource(R.string.label_today),
                ),
                todayProgress = todayBarProgress,
                previousDayLabel = formatDayHeader(yesterday, dayHeaderFormat),
                previousStepsLabel = pluralStringResource(R.plurals.steps_word, previewPreviousSteps),
                previousCountText = Util.formatSteps(previewPreviousSteps),
                previousDialogTitle = stringResource(
                    R.string.edit_step_count_for_date,
                    editTitle,
                    yesterday.toString(),
                ),
                previousProgress = previousBarProgress,
                cancelLabel = stringResource(android.R.string.cancel),
                okLabel = stringResource(android.R.string.ok),
            )
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.hint_step_count_message))
            HideAllHintsOption(hideAllHints) { hideAllHints = it }
        }
    }
}

@Composable
private fun HintChipOverlay(
    rootOrigin: State<Offset>,
    rootSize: State<IntSize>,
    scrollViewportTop: State<Float>,
    calendarTitleRect: State<Rect?>,
    stepCountRect: State<Rect?>,
    showHero: Boolean,
    showCalendar: Boolean,
    showStep: Boolean,
    heroJitter: Pair<Int, Int>,
    calendarJitter: Pair<Int, Int>,
    stepJitter: Pair<Int, Int>,
    scrollOffset: () -> Int,
    heroDescription: String,
    calendarDescription: String,
    stepDescription: String,
    onHeroClick: () -> Unit,
    onCalendarClick: () -> Unit,
    onStepClick: () -> Unit,
) {
    val density = LocalDensity.current
    val origin = rootOrigin.value
    val rootWidth = rootSize.value.width
    val contentTopPx = (scrollViewportTop.value - origin.y).roundToInt().coerceAtLeast(0)
    val heroSize = 36.dp
    val calendarSize = 26.dp
    val stepSize = 28.dp
    val heroChipPx = with(density) { heroSize.roundToPx() }
    val calendarChipPx = with(density) { calendarSize.roundToPx() }
    val stepChipPx = with(density) { stepSize.roundToPx() }
    val heroPos = stepCountRect.value?.let { r ->
        val top = r.top - origin.y - contentTopPx
        IntOffset(
            (rootWidth - heroChipPx - with(density) { 28.dp.toPx() } -
                with(density) { heroJitter.first.dp.toPx() }).roundToInt(),
            (top + r.height - with(density) { 6.dp.toPx() } - heroChipPx / 2f +
                with(density) { heroJitter.second.dp.toPx() }).roundToInt(),
        )
    }
    val calendarPos = calendarTitleRect.value?.let { r ->
        val left = r.left - origin.x
        val top = r.top - origin.y - contentTopPx
        IntOffset(
            (left + r.width + with(density) { 6.dp.toPx() } +
                with(density) { calendarJitter.first.dp.toPx() }).roundToInt(),
            (top + (r.height - calendarChipPx) / 2f - with(density) { 4.dp.toPx() } +
                with(density) { calendarJitter.second.dp.toPx() }).roundToInt(),
        )
    }
    val stepPos = stepCountRect.value?.let { r ->
        val left = r.left - origin.x
        val top = r.top - origin.y - contentTopPx
        IntOffset(
            (left - stepChipPx - with(density) { 9.dp.toPx() } -
                with(density) { stepJitter.first.dp.toPx() }).roundToInt(),
            (top + r.height * 0.30f - stepChipPx / 2f -
                with(density) { 3.dp.toPx() } +
                with(density) { stepJitter.second.dp.toPx() }).roundToInt(),
        )
    }
    Box(
        Modifier
            .fillMaxSize()
            .padding(top = with(density) { contentTopPx.toDp() })
            .clipToBounds(),
    ) {
        FloatingHelpChip(
            visible = showHero,
            position = heroPos,
            size = heroSize,
            description = heroDescription,
            scrollOffset = scrollOffset,
            onClick = onHeroClick,
        )
        FloatingHelpChip(
            visible = showCalendar,
            position = calendarPos,
            size = calendarSize,
            description = calendarDescription,
            scrollOffset = scrollOffset,
            onClick = onCalendarClick,
        )
        FloatingHelpChip(
            visible = showStep,
            position = stepPos,
            size = stepSize,
            description = stepDescription,
            scrollOffset = scrollOffset,
            onClick = onStepClick,
        )
    }
}

@Composable
private fun FloatingHelpChip(
    visible: Boolean,
    position: IntOffset?,
    size: Dp,
    description: String,
    scrollOffset: () -> Int,
    onClick: () -> Unit,
) {
    if (!visible || position == null) return
    HelpChip(
        description = description,
        onClick = onClick,
        size = size,
        modifier = Modifier.offset { IntOffset(position.x, position.y - scrollOffset()) },
    )
}

@Composable
private fun HideAllHintsOption(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 16.dp)
            .toggleable(
                value = checked,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Checkbox,
            ) { onCheckedChange(it) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null, colors = checkboxColors())
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.hint_hide_all))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterPickerDialog(
    filters: FilterVisibility,
    onApply: (FilterVisibility) -> Unit,
    onDismiss: () -> Unit,
) {
    var yearsOn by remember { mutableStateOf(filters.years) }
    var rangesOn by remember { mutableStateOf(filters.ranges) }
    StepsyDialog(
        title = stringResource(R.string.filters_title),
        onDismiss = onDismiss,
        confirmText = stringResource(android.R.string.ok),
        onConfirm = { onApply(FilterVisibility(yearsOn, rangesOn)) },
    ) {
        FlowRow(
            modifier = Modifier.padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChipLabel(stringResource(R.string.label_today), on = true, onClick = null)
            StepRange.entries.filter { it != StepRange.TODAY }.forEach { r ->
                FilterChipLabel(stringResource(r.label), on = r in rangesOn) {
                    rangesOn = if (r in rangesOn) rangesOn - r else rangesOn + r
                }
            }
            FilterChipLabel(stringResource(R.string.filters_years), on = yearsOn) { yearsOn = !yearsOn }
        }
    }
}

@Composable
internal fun FilterChipLabel(label: String, on: Boolean, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val c = StepsyTheme.colors
    val bg by animateColorAsState(if (on) c.accentBright else c.muted, tween(200), label = "chipBg")
    val ink by animateColorAsState(if (on) c.onAccent else c.accent, tween(200), label = "chipInk")
    Text(
        label, fontSize = 14.sp, maxLines = 1,
        fontWeight = if (on) FontWeight.Bold else FontWeight.SemiBold,
        color = ink,
        modifier = modifier
            .clip(CircleShape)
            .background(bg)
            .clickable(enabled = onClick != null) { onClick?.invoke() }
            .padding(horizontal = 16.dp, vertical = 7.dp),
    )
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun TopBar(
    onOpen: (Class<out Activity>, Int?) -> Unit,
    showToday: Boolean,
    onToday: () -> Unit,
    newMilestones: Boolean,
    milestoneTarget: Int,
) {
    val c = StepsyTheme.colors
    var open by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).heightIn(min = 48.dp)) {
        AnimatedVisibility(showToday, Modifier.align(Alignment.Center), enter = fadeIn() + scaleIn(), exit = fadeOut() + scaleOut()) {

            Row(
                Modifier
                    .clip(CircleShape)
                    .background(if (c.flat) Color.Transparent else c.muted)
                    .then(
                        when {
                            c.outlined -> Modifier.border(1.dp, c.controlOutline, CircleShape)
                            c.flat -> Modifier
                            else -> Modifier.border(1.dp, c.accent.copy(alpha = 0.3f), CircleShape)
                        }
                    )
                    .clickable(onClick = onToday)
                    .padding(start = 10.dp, end = 15.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painterResource(R.drawable.ic_chevron_right),
                    stringResource(R.string.label_today),
                    Modifier
                        .rotate(180f)
                        .padding(start = 10.dp)
                        .size(16.dp),
                    tint = c.accent,
                )
                Text(
                    stringResource(R.string.label_today).uppercase(),
                    fontSize = 12.sp,
                    letterSpacing = 2.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = c.accent,
                )
            }
        }
        Row(
            Modifier.align(Alignment.CenterEnd),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(if (c.flat) Color.Transparent else c.muted)
                        .then(if (c.outlined) Modifier.border(1.dp, c.controlOutline, CircleShape) else Modifier)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = LocalIndication.current,
                            onClick = { onOpen(AchievementsActivity::class.java, milestoneTarget.takeIf { newMilestones }) },
                        ),
                )
                Box {
                    Icon(
                        painter = painterResource(
                            if (newMilestones) R.drawable.ic_trophy_filled else R.drawable.ic_trophy
                        ),
                        contentDescription = stringResource(R.string.achievements_title),
                        modifier = Modifier.size(24.dp),
                        tint = c.accent,
                    )
                    if (newMilestones) {
                        Box(
                            Modifier
                                .align(Alignment.TopEnd)
                                .offset(x = 6.dp, y = (-6).dp)
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(StepsyTheme.colors.special)
                                .border(1.dp, StepsyTheme.colors.muted, CircleShape),
                        )
                    }
                }
            }

            Box {
                Box(
                    Modifier.size(48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(if (c.flat) Color.Transparent else c.muted)
                            .then(if (c.outlined) Modifier.border(1.dp, c.controlOutline, CircleShape) else Modifier)
                            .clickable { open = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(
                                androidx.appcompat.R.drawable.abc_ic_menu_overflow_material
                            ),
                            contentDescription = stringResource(R.string.settings),
                            tint = c.accent,
                        )
                    }
                }

                DropdownMenu(
                    expanded = open,
                    onDismissRequest = { open = false },
                    containerColor = StepsyTheme.colors.dialogSurface,
                    shape = RoundedCornerShape(16.dp),
                ) {
                    listOf(
                        R.drawable.icon_report to (R.string.reports_title to ReportsActivity::class.java),
                        R.drawable.ic_target to (R.string.daily_goals to DailyGoalsActivity::class.java),
                        R.drawable.ic_settings to (R.string.settings to SettingsActivity::class.java),
                        R.drawable.ic_info to (R.string.about_stepsy to AboutActivity::class.java),
                    ).forEach { (icon, item) ->
                        val (label, cls) = item

                        DropdownMenuItem(
                            text = { Text(stringResource(label), fontSize = 16.sp) },
                            leadingIcon = {
                                Icon(
                                    painterResource(icon),
                                    null,
                                    Modifier.size(24.dp),
                                    tint = StepsyTheme.colors.accent,
                                )
                            },
                            onClick = {
                                open = false
                                onOpen(cls, null)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterBarCaret(visible: Boolean, onClick: () -> Unit) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + scaleIn(initialScale = 0.5f),
        exit = fadeOut() + scaleOut(targetScale = 0.5f),
    ) {
        Box(
            Modifier
                .width(48.dp)
                .height(30.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_chevron_up),
                stringResource(R.string.home_show_filter_bar),
                tint = StepsyTheme.colors.accent.copy(alpha = 0.6f),
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PauseFab(
    paused: Boolean,
    pulse: Animatable<Float, AnimationVector1D>,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val container by animateColorAsState(
        if (paused) StepsyTheme.colors.special else StepsyTheme.colors.accentBright,
        label = "fabColor",
    )
    val label = stringResource(if (paused) R.string.action_resume else R.string.action_pause)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .graphicsLayer { scaleX = pulse.value; scaleY = pulse.value }
            .clip(CircleShape).background(container)
            .combinedClickable(onClickLabel = label, onClick = onClick, onLongClick = { if (!paused) onLongClick() }, role = Role.Button)
            .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow))
            .height(56.dp).padding(horizontal = 16.dp),
    ) {
        AnimatedContent(
            targetState = paused,
            transitionSpec = {
                (scaleIn(spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium), initialScale = 0.4f) + fadeIn())
                    .togetherWith(scaleOut(targetScale = 0.4f) + fadeOut())
            },
            label = "fabIcon",
        ) { isPaused ->
            Icon(
                painterResource(if (isPaused) R.drawable.ic_play else R.drawable.ic_pause),
                label, tint = if (isPaused) StepsyTheme.colors.onSpecial else StepsyTheme.colors.onAccent,
                modifier = Modifier.size(24.dp),
            )
        }
        if (paused) {
            Text(label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                color = StepsyTheme.colors.onSpecial, modifier = Modifier.padding(start = 8.dp, end = 4.dp))
        }
    }
}
