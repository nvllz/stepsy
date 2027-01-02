package com.nvllz.stepsy.service

import android.content.Context
import android.util.Log
import com.nvllz.stepsy.util.AppPreferences
import com.nvllz.stepsy.util.Database

internal data class HealthConnectCheckpointResult(
    val steps: Int,
    val goalReachedToday: Boolean,
    val shouldNotifyGoal: Boolean,
)

/** Applies the Health Connect aggregate checkpoint to the persisted/displayed daily total. */
internal class HealthConnectCheckpointHandler(
    private val context: Context,
) {
    /** Reconcile only the visible total; Stepsy's local sensor history remains separately stored. */
    fun applyHealthConnectCheckpoint(
        date: String,
        today: String,
        currentDate: String,
        currentSteps: Int,
        aggregate: Int,
        liveDeltaDuringRead: Int,
        dailyGoalTarget: Int,
        goalAlreadyReached: Boolean,
    ): HealthConnectCheckpointResult? {
        if (date != today || currentDate != today) return null

        // Record provenance before persisting the visible total. If the service restarts before
        // a local sensor row exists, AppPreferences.steps must not be mistaken for Stepsy data.
        runCatching { Database.getInstance(context).markHealthConnectReadDate(date) }
            .onFailure { Log.w(TAG, "Could not mark today's Health Connect checkpoint as imported", it) }

        // A successful checkpoint is authoritative. Local sensor deltas continue updating the
        // live counter between checkpoints, but must not be added here because Health Connect may
        // already contain the phone's independently recorded steps for the same interval.
        val steps = HealthConnectSyncPolicy.totalFromAggregateAndLiveDelta(
            aggregateSteps = aggregate,
            liveDelta = liveDeltaDuringRead,
        )
        AppPreferences.healthConnectDate = date
        // Store only the fixed Health Connect checkpoint. The in-flight live delta remains local
        // and provisional until the next successful checkpoint reconciles it.
        AppPreferences.healthConnectSteps = aggregate.coerceAtLeast(0)

        val shouldNotifyGoal = dailyGoalTarget > 0 &&
            steps >= dailyGoalTarget &&
            currentSteps < dailyGoalTarget &&
            !goalAlreadyReached
        val goalReachedToday = if (shouldNotifyGoal) {
            true
        } else {
            dailyGoalTarget > 0 && steps >= dailyGoalTarget
        }

        return HealthConnectCheckpointResult(
            steps = steps,
            goalReachedToday = goalReachedToday,
            shouldNotifyGoal = shouldNotifyGoal,
        )
    }

    private companion object {
        const val TAG = "MotionService"
    }
}
