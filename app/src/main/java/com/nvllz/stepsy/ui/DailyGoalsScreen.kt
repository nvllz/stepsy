package com.nvllz.stepsy.ui

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nvllz.stepsy.R
import com.nvllz.stepsy.service.MotionService
import com.nvllz.stepsy.ui.components.ChoiceDialog
import com.nvllz.stepsy.ui.components.CircleIconButton
import com.nvllz.stepsy.ui.components.CountText
import com.nvllz.stepsy.ui.components.Panel
import com.nvllz.stepsy.ui.components.PillSelector
import com.nvllz.stepsy.ui.components.ScreenHeader
import com.nvllz.stepsy.ui.components.SectionLabel
import com.nvllz.stepsy.ui.components.SettingDivider
import com.nvllz.stepsy.ui.components.SettingGroup
import com.nvllz.stepsy.ui.components.SettingRow
import com.nvllz.stepsy.ui.components.StepsyDialog
import com.nvllz.stepsy.ui.components.SwitchSetting
import com.nvllz.stepsy.ui.components.fieldColors
import com.nvllz.stepsy.ui.components.fieldOutline
import com.nvllz.stepsy.ui.theme.Chivo
import com.nvllz.stepsy.ui.theme.StepsyTheme
import com.nvllz.stepsy.util.AppPreferences
import com.nvllz.stepsy.util.GoalNotificationWorker
import com.nvllz.stepsy.util.NotificationChannels
import com.nvllz.stepsy.util.Util
import com.nvllz.stepsy.util.WidgetManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.time.LocalDate
import kotlin.math.roundToInt

@Composable
fun DailyGoalsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val goal by prefsState({ AppPreferences.dailyGoalTargetFlow() }, { AppPreferences.dailyGoalTarget })
    val steps by prefsState({ AppPreferences.stepsFlow() }, { AppPreferences.steps })
    val notify by prefsState({ AppPreferences.dailyGoalNotificationFlow() }, { AppPreferences.dailyGoalNotification })
    val progress by prefsState(
        { AppPreferences.dailyGoalNotificationProgressbarFlow() },
        { AppPreferences.dailyGoalNotificationProgressbar },
    )
    val encouraging by prefsState(
        { AppPreferences.encouragingNotificationsFlow() },
        { AppPreferences.encouragingNotifications },
    )
    val live by prefsState({ AppPreferences.liveNotificationFlow() }, { AppPreferences.liveNotification })

    var blocked by remember { mutableStateOf(blockedChannels(ctx)) }
    val liveOff = blocked[MotionService.STEP_CHANNEL_ID] == true
    val liveSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA
    val liveMode = liveSupported && live
    var promotionOff by remember { mutableStateOf(liveSupported && !NotificationChannels.canPromote(ctx)) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                blocked = blockedChannels(ctx)
                promotionOff = liveSupported && !NotificationChannels.canPromote(ctx)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var editingGoal by rememberSaveable { mutableStateOf(false) }
    var choosingProgress by rememberSaveable { mutableStateOf(false) }
    var soundAlerts by rememberSaveable { mutableStateOf(false) }
    var showHelp by rememberSaveable { mutableStateOf(false) }
    val percentFormat = remember { NumberFormat.getPercentInstance() }

    val initial = remember {
        val stored = AppPreferences.encouragingThresholds.sorted().map { it.coerceIn(10, 95) }
        val two = stored.size >= 2
        val first = (stored.getOrNull(0) ?: 50).coerceIn(10, if (two) 90 else 95)
        val second = if (two) stored.getOrNull(1)!!.coerceIn(first + 5, 95) else first
        two to listOf(first, second)
    }
    var twoReminders by rememberSaveable { mutableStateOf(initial.first) }
    var low by rememberSaveable { mutableStateOf(initial.second[0] / 100f) }
    var high by rememberSaveable { mutableStateOf(initial.second[1] / 100f) }

    fun pushNotification(showProgress: Boolean, target: Int) {
        ctx.startService(Intent(ctx, MotionService::class.java).apply {
            action = "UPDATE_NOTIFICATION"
            putExtra("show_progressbar", showProgress)
            putExtra("daily_target", target)
        })
    }

    fun openChannel(channel: String) {
        NotificationChannels.ensureAll(ctx)
        NotificationChannels.open(ctx, channel)
    }

    fun setGoal(value: Int) {
        scope.launch {
            AppPreferences.dailyGoalTarget = value
            pushNotification(progress, value)
            WidgetManager.updateAllWidgets(ctx)
        }
    }

    fun commitReminders(lowValue: Float, highValue: Float, two: Boolean) {
        val values = if (two) {
            listOf(lowValue.toPercent(), highValue.toPercent())
        } else {
            listOf(lowValue.toPercent())
        }
        scope.launch {
            AppPreferences.encouragingThresholds = values.toSet()
            GoalNotificationWorker.invalidateEncouragingSettings()
        }
    }

    Column(Modifier.fillMaxSize().background(StepsyTheme.colors.background).statusBarsPadding()) {
        ScreenHeader(
            title = stringResource(R.string.daily_goals),
            onBack = onBack,
            action = {
                CircleIconButton(onClick = { showHelp = true }) {
                    Icon(
                        painterResource(R.drawable.ic_help),
                        stringResource(R.string.daily_goals),
                        Modifier.size(24.dp),
                    )
                }
            },
        )

        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        ) {
            Spacer(Modifier.height(8.dp))
            GoalHero(
                goal = goal,
                steps = steps,
                onEdit = { editingGoal = true },
                onPick = ::setGoal,
            )

            AnimatedVisibility(
                visible = goal > 0,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                Column {
                    SectionLabel(stringResource(R.string.section_goal_alerts))
                    SettingGroup {
                        SwitchSetting(
                            title = stringResource(R.string.daily_goal_notification),
                            summary = if (blocked[NotificationChannels.GOAL] == true) {
                                stringResource(R.string.channel_blocked)
                            } else {
                                null
                            },
                            icon = R.drawable.ic_speakerphone,
                            checked = notify,
                            onCheckedChange = { on ->
                                if (on && blocked[NotificationChannels.GOAL] == true) {
                                    openChannel(NotificationChannels.GOAL)
                                } else {
                                    scope.launch { AppPreferences.dailyGoalNotification = on }
                                }
                            },
                        )
                        SettingDivider()
                        SwitchSetting(
                            title = stringResource(R.string.encouraging_notifications),
                            summary = stringResource(
                                if (blocked[NotificationChannels.REMINDERS] == true) R.string.channel_blocked
                                else R.string.encouraging_notifications_summary,
                            ),
                            icon = R.drawable.ic_notify,
                            checked = encouraging,
                            onCheckedChange = { on ->
                                if (on && blocked[NotificationChannels.REMINDERS] == true) {
                                    openChannel(NotificationChannels.REMINDERS)
                                } else {
                                    scope.launch { AppPreferences.encouragingNotifications = on }
                                }
                            },
                        )
                        AnimatedVisibility(
                            visible = encouraging,
                            enter = fadeIn() + expandVertically(),
                            exit = fadeOut() + shrinkVertically(),
                        ) {
                            Column {
                                Column(
                                    Modifier.padding(start = 56.dp, end = 20.dp, top = 14.dp, bottom = 10.dp),
                                ) {
                                    PillSelector(
                                        options = listOf(
                                            1 to stringResource(R.string.reminders_one),
                                            2 to stringResource(R.string.reminders_two),
                                        ),
                                        selected = if (twoReminders) 2 else 1,
                                        onSelect = { count ->
                                            val toTwo = count == 2
                                            if (toTwo != twoReminders) {
                                                twoReminders = toTwo
                                                if (toTwo) {
                                                    low = 0.50f
                                                    high = 0.85f
                                                    commitReminders(low, high, true)
                                                } else {
                                                    low = 0.85f
                                                    high = 0.85f
                                                    commitReminders(low, high, false)
                                                }
                                            }
                                        },
                                        modifier = Modifier.padding(top = 8.dp),
                                    )
                                    AnimatedContent(
                                        targetState = twoReminders,
                                        modifier = Modifier.padding(top = 12.dp),
                                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                                        label = "reminderCount",
                                    ) { two ->
                                        val accent = StepsyTheme.colors.accent
                                        val accentBright = StepsyTheme.colors.accentBright
                                        val onAccent = StepsyTheme.colors.onAccent
                                        if (two) {
                                            RangeSlider(
                                                value = low..high,
                                                onValueChange = { range ->
                                                    if (range.start != low) {
                                                        low = range.start.coerceAtMost(high - 0.05f)
                                                    } else {
                                                        high = range.endInclusive.coerceAtLeast(low + 0.05f)
                                                    }
                                                },
                                                onValueChangeFinished = {
                                                    commitReminders(low, high, true)
                                                },
                                                valueRange = 0.10f..0.95f,
                                                steps = 16,
                                                colors = SliderDefaults.colors(
                                                    thumbColor = accentBright,
                                                    activeTrackColor = accentBright,
                                                    inactiveTrackColor = accent.copy(alpha = 0.18f),
                                                    activeTickColor = onAccent,
                                                    inactiveTickColor = accent.copy(alpha = 0.40f),
                                                ),
                                            )
                                        } else {
                                            Slider(
                                                value = low,
                                                onValueChange = { low = it },
                                                onValueChangeFinished = {
                                                    commitReminders(low, high, false)
                                                },
                                                valueRange = 0.10f..0.95f,
                                                steps = 16,
                                                colors = SliderDefaults.colors(
                                                    thumbColor = accentBright,
                                                    activeTrackColor = accentBright,
                                                    inactiveTrackColor = accent.copy(alpha = 0.18f),
                                                    activeTickColor = onAccent,
                                                    inactiveTickColor = accent.copy(alpha = 0.40f),
                                                ),
                                            )
                                        }
                                    }
                                    Text(
                                        if (twoReminders) {
                                            stringResource(
                                                R.string.reminder_double_summary,
                                                percentFormat.format(low.toDouble()),
                                                percentFormat.format(high.toDouble()),
                                            )
                                        } else {
                                            stringResource(
                                                R.string.reminder_single_summary,
                                                percentFormat.format(low.toDouble()),
                                            )
                                        },
                                        fontSize = 12.sp,
                                        lineHeight = 16.sp,
                                        color = StepsyTheme.colors.accent.copy(alpha = 0.7f),
                                        textAlign = TextAlign.Center,
                                        style = TextStyle(
                                            lineBreak = LineBreak(
                                                strictness = LineBreak.Strictness.Default,
                                                wordBreak = LineBreak.WordBreak.Default,
                                                strategy = LineBreak.Strategy.Balanced,
                                            ),
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 4.dp),
                                    )
                                }
                                SettingDivider()
                                SettingRow(
                                    title = stringResource(R.string.encouraging_sample),
                                    icon = R.drawable.ic_notifications_active,
                                    onClick = {
                                        if (blocked[NotificationChannels.REMINDERS] == true) {
                                            openChannel(NotificationChannels.REMINDERS)
                                        } else {
                                            GoalNotificationWorker.showEncouragingNotification(
                                                ctx.applicationContext, goal, steps, demo = true,
                                            )
                                        }
                                    },
                                    trailing = {},
                                )
                            }
                        }
                    }
                }
            }

            SectionLabel(stringResource(R.string.section_notifications))
            SettingGroup {
                SettingRow(
                    title = stringResource(R.string.step_notification_title),
                    summary = stringResource(
                        when {
                            liveOff -> R.string.live_notification_off
                            liveMode && promotionOff -> R.string.channel_blocked
                            liveMode && blocked[MotionService.LIVE_UPDATE_CHANNEL_ID] == true -> R.string.channel_blocked
                            liveMode -> R.string.live_walk_description
                            progress -> R.string.live_steps_progress
                            else -> R.string.live_steps_only
                        },
                    ),
                    icon = R.drawable.ic_progress,
                    onClick = { choosingProgress = true },
                )
                SettingDivider()
                SettingRow(
                    title = stringResource(R.string.notification_settings_row),
                    summary = stringResource(R.string.notification_settings_summary),
                    icon = R.drawable.ic_settings,
                    onClick = { soundAlerts = true },
                )
            }

            if (soundAlerts) {
                StepsyDialog(
                    title = stringResource(R.string.notification_settings_row),
                    onDismiss = { soundAlerts = false },
                    confirmText = null,
                    dismissText = null,
                ) {
                    SettingGroup {
                        val channels = buildList {
                            add(NotificationChannels.REMINDERS to R.string.channel_reminders_name)
                            add(MotionService.STEP_CHANNEL_ID to R.string.notification_category_steps_day)
                            add(NotificationChannels.GOAL to R.string.records_goal_reached)
                            if (liveMode) {
                                add(NotificationChannels.LIVE_UPDATE to R.string.notification_category_live_update)
                            }
                        }
                        channels.forEachIndexed { index, (channel, name) ->
                            if (index > 0) SettingDivider()
                            SettingRow(
                                title = stringResource(name),
                                summary = if (blocked[channel] == true) {
                                    stringResource(R.string.channel_blocked)
                                } else {
                                    null
                                },
                                onClick = { openChannel(channel) },
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.navigationBarsPadding().height(24.dp))
        }
    }

    if (showHelp) DailyGoalHelpDialog(onDismiss = { showHelp = false })

    if (editingGoal) {
        GoalDialog(
            initial = goal,
            onSave = { value ->
                editingGoal = false
                setGoal(value)
            },
            onDismiss = { editingGoal = false },
        )
    }

    if (choosingProgress) {
        val off = stringResource(R.string.live_notification_off)
        val stepsOnly = stringResource(R.string.live_steps_only)
        val withProgress = stringResource(R.string.live_steps_progress)
        val liveLabel = stringResource(R.string.live_notification_title)
        ChoiceDialog(
            title = stringResource(R.string.step_notification_title),
            options = buildList {
                add(0 to off)
                add(1 to stepsOnly)
                add(2 to withProgress)
                if (liveSupported) add(3 to liveLabel)
            },
            selected = when {
                liveOff -> 0
                liveMode -> 3
                progress -> 2
                else -> 1
            },
            onSelect = { choice ->
                choosingProgress = false
                when (choice) {
                    0 -> openChannel(MotionService.STEP_CHANNEL_ID)
                    1, 2 -> {
                        val showProgress = choice == 2
                        scope.launch {
                            AppPreferences.liveNotification = false
                            AppPreferences.dailyGoalNotificationProgressbar = showProgress
                            pushNotification(showProgress, AppPreferences.dailyGoalTarget)
                        }
                        if (liveOff) openChannel(MotionService.STEP_CHANNEL_ID)
                    }
                    3 -> {
                        scope.launch {
                            AppPreferences.liveNotification = true
                            AppPreferences.dailyGoalNotificationProgressbar = false
                            pushNotification(false, AppPreferences.dailyGoalTarget)
                        }
                        when {
                            liveOff -> openChannel(MotionService.STEP_CHANNEL_ID)
                            blocked[MotionService.LIVE_UPDATE_CHANNEL_ID] == true ->
                                openChannel(MotionService.LIVE_UPDATE_CHANNEL_ID)
                            promotionOff -> NotificationChannels.openPromotion(ctx)
                        }
                    }
                }
            },
            onDismiss = { choosingProgress = false },
        )
    }
}

@Composable
fun DailyGoalHelpDialog(onDismiss: () -> Unit) {
    StepsyDialog(
        title = stringResource(R.string.daily_goals),
        onDismiss = onDismiss,
        confirmText = stringResource(android.R.string.ok),
        onConfirm = onDismiss,
        dismissText = null,
    ) {
        Text(stringResource(R.string.daily_goal_help_message))
    }
}

@Composable
private fun <T> prefsState(flow: () -> Flow<T>, initial: () -> T): State<T> {
    val remembered = remember { flow() }
    return remembered.collectAsStateWithLifecycle(initialValue = remember { initial() })
}

private fun blockedChannels(ctx: Context): Map<String, Boolean> =
    listOf(
        NotificationChannels.GOAL,
        NotificationChannels.REMINDERS,
        MotionService.STEP_CHANNEL_ID,
        MotionService.LIVE_UPDATE_CHANNEL_ID,
    ).associateWith { NotificationChannels.isBlocked(ctx, it) }

private fun Float.toPercent(): Int = (this * 100).roundToInt()

private const val GOAL_ENTER_MS = 250
private const val GOAL_EXIT_MS = 200
private const val GOAL_PILL_LAYOUT_MS = 60

private data class GoalPastStats(val reachedTimes: Int, val streakDays: Int)

private fun Map<LocalDate, Int>.goalStats(goal: Int, today: LocalDate): GoalPastStats {
    var reached = 0
    for ((date, daySteps) in this) if (date < today && daySteps >= goal) reached++
    var streak = 0
    var day = today.minusDays(1)
    while ((this[day] ?: 0) >= goal) {
        streak++
        day = day.minusDays(1)
    }
    return GoalPastStats(reached, streak)
}

@Composable
private fun GoalHero(
    goal: Int,
    steps: Int,
    onEdit: () -> Unit,
    onPick: (Int) -> Unit,
) {
    val ctx = LocalContext.current
    val c = StepsyTheme.colors
    val off = stringResource(R.string.goal_preset_off)
    val custom = stringResource(R.string.goal_preset_custom)
    val presets = Util.GOAL_PRESETS.zip(
        listOf(off) + Util.GOAL_PRESETS.drop(1).map { Util.formatShortSteps(it.toLong(), ctx) }
    )
    val isPreset = presets.any { it.first == goal }
    val selected = if (isPreset) goal else -1
    val options = presets + (-1 to custom)
    var history by remember { mutableStateOf<Map<LocalDate, Int>?>(null) }
    var heroShownGoal by remember { mutableIntStateOf(goal) }
    var heroShownSteps by remember { mutableIntStateOf(steps) }
    if (goal > 0) {
        heroShownGoal = goal
        heroShownSteps = steps
    }
    LaunchedEffect(Unit) {
        history = withContext(Dispatchers.IO) { stepsByDay(ctx) }
    }
    val displayGoal = if (goal > 0) goal else heroShownGoal
    val pastStats = remember(history, displayGoal) {
        val days = history
        if (days == null || displayGoal <= 0) null
        else days.goalStats(displayGoal, Util.logicalToday())
    }
    val shownTodayReached = displayGoal > 0 && heroShownSteps >= displayGoal
    val reachedTimes = pastStats?.let { it.reachedTimes + if (shownTodayReached) 1 else 0 }
    val streakDays = pastStats?.let { it.streakDays + if (shownTodayReached) 1 else 0 } ?: 0
    val showStreak = streakDays > 1
    var pillShownStreakDays by remember { mutableIntStateOf(streakDays) }
    var pillShownTodayReached by remember { mutableStateOf(shownTodayReached) }
    if (showStreak) {
        pillShownStreakDays = streakDays
        pillShownTodayReached = shownTodayReached
    }

    Panel(
        Modifier.clip(RoundedCornerShape(24.dp)).clickable(
            onClickLabel = stringResource(R.string.daily_goal_target),
            role = Role.Button,
            onClick = onEdit,
        ),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AnimatedContent(
                targetState = goal > 0,
                transitionSpec = {
                    (fadeIn(tween(GOAL_ENTER_MS)) + scaleIn(tween(GOAL_ENTER_MS), initialScale = 0.95f)) togetherWith
                            fadeOut(tween(GOAL_EXIT_MS))
                },
                contentAlignment = Alignment.Center,
                label = "goalState",
            ) { hasGoal ->
                Column(
                    Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (hasGoal) {
                        CountText(
                            heroShownGoal, Util::formatSteps,
                            TextStyle(
                                fontSize = 52.sp, lineHeight = 56.sp, fontWeight = FontWeight.Bold,
                                fontFamily = Chivo,
                                fontFeatureSettings = "tnum",
                                textAlign = TextAlign.Center,
                                color = MaterialTheme.colorScheme.onSurface,
                            ),
                            duration = GOAL_ENTER_MS,
                        )
                        Text(
                            pluralStringResource(R.plurals.steps_word, heroShownGoal).uppercase(),
                            fontSize = 12.sp, letterSpacing = 2.sp, fontWeight = FontWeight.SemiBold,
                            color = c.accent, modifier = Modifier.offset(y = (-2).dp),
                        )
                    } else {
                        Box(
                            Modifier.size(56.dp).clip(CircleShape)
                                .then(if (c.flat) Modifier else Modifier.background(c.muted))
                                .then(if (c.outlined) Modifier.border(1.dp, c.controlOutline, CircleShape) else Modifier),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_target),
                                null,
                                tint = c.accent,
                                modifier = Modifier.size(30.dp),
                            )
                        }
                        Text(
                            stringResource(R.string.daily_goal_none),
                            fontSize = 28.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold,
                            fontFamily = Chivo, textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            }
            PillSelector(
                options = options,
                selected = selected,
                onSelect = { value -> if (value < 0) onEdit() else onPick(value) },
                chipPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp),
                modifier = Modifier.padding(top = 16.dp),
            )
            AnimatedVisibility(
                visible = goal > 0,
                enter = fadeIn(tween(GOAL_ENTER_MS)) + expandVertically(tween(GOAL_ENTER_MS)),
                exit = fadeOut(tween(GOAL_EXIT_MS)) + shrinkVertically(tween(GOAL_EXIT_MS)),
            ) {
                Box(
                    Modifier.fillMaxWidth().padding(top = 10.dp).height(22.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (history != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AnimatedContent(
                                targetState = reachedTimes,
                                transitionSpec = {
                                    fadeIn(tween(GOAL_ENTER_MS)) togetherWith fadeOut(tween(GOAL_EXIT_MS))
                                },
                                contentAlignment = Alignment.Center,
                                label = "goalReachedFooter",
                            ) { times ->
                                if (times != null) {
                                    Text(
                                        pluralStringResource(R.plurals.goal_reached_times, times, times),
                                        fontSize = 12.sp, lineHeight = 16.sp,
                                        color = c.accent.copy(alpha = 0.7f),
                                    )
                                }
                            }
                            AnimatedVisibility(
                                visible = showStreak,
                                enter = fadeIn(tween(GOAL_ENTER_MS)) +
                                        scaleIn(tween(GOAL_ENTER_MS), initialScale = 0.5f) +
                                        expandHorizontally(tween(GOAL_PILL_LAYOUT_MS), expandFrom = Alignment.Start),
                                exit = fadeOut(tween(GOAL_EXIT_MS)) +
                                        scaleOut(tween(GOAL_EXIT_MS), targetScale = 0.5f) +
                                        shrinkHorizontally(
                                            tween(
                                                durationMillis = GOAL_PILL_LAYOUT_MS,
                                                delayMillis = GOAL_EXIT_MS - GOAL_PILL_LAYOUT_MS,
                                            ),
                                            shrinkTowards = Alignment.Start,
                                        ),
                            ) {
                                val description = pluralStringResource(
                                    R.plurals.streak_segment_description, pillShownStreakDays, pillShownStreakDays,
                                )
                                Row(
                                    Modifier
                                        .padding(start = 8.dp)
                                        .clearAndSetSemantics { contentDescription = description }
                                        .clip(CircleShape)
                                        .background(c.accentBright)
                                        .padding(start = 5.dp, end = 7.dp, top = 2.dp, bottom = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    AnimatedContent(
                                        targetState = pillShownTodayReached,
                                        modifier = Modifier.padding(end = 3.dp),
                                        transitionSpec = {
                                            (fadeIn(tween(GOAL_ENTER_MS)) +
                                                    scaleIn(tween(GOAL_ENTER_MS), initialScale = 0.4f)) togetherWith
                                                    (fadeOut(tween(GOAL_EXIT_MS)) +
                                                            scaleOut(tween(GOAL_EXIT_MS), targetScale = 0.4f))
                                        },
                                        contentAlignment = Alignment.Center,
                                        label = "goalStreakStar",
                                    ) { reached ->
                                        Icon(
                                            painterResource(
                                                if (reached) R.drawable.ic_star_filled else R.drawable.ic_star,
                                            ),
                                            null,
                                            tint = c.onAccent,
                                            modifier = Modifier.size(12.dp),
                                        )
                                    }
                                    Text(
                                        pluralStringResource(
                                            R.plurals.days_with_count, pillShownStreakDays, pillShownStreakDays,
                                        ),
                                        fontSize = 12.sp, lineHeight = 16.sp,
                                        fontWeight = FontWeight.Bold, color = c.onAccent,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GoalDialog(initial: Int, onSave: (Int) -> Unit, onDismiss: () -> Unit) {
    var value by remember {
        val start = if (initial > 0) initial.toString() else ""
        mutableStateOf(TextFieldValue(start, TextRange(start.length)))
    }
    val parsed = value.text.filter(Char::isDigit).take(6).toIntOrNull()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    StepsyDialog(
        title = stringResource(R.string.daily_goal_target),
        onDismiss = onDismiss,
        confirmText = stringResource(android.R.string.ok),
        onConfirm = { parsed?.let(onSave) },
        confirmEnabled = parsed != null,
    ) {
        val shape = RoundedCornerShape(16.dp)
        TextField(
            value = value,
            onValueChange = { value = it },
            singleLine = true,
            shape = shape,
            colors = fieldColors(),
            placeholder = { Text(stringResource(R.string.daily_goal_hint)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth().fieldOutline(shape).focusRequester(focus),
        )
    }
}
