package com.nvllz.stepsy.service

import android.content.Context

internal class ActivityRecognitionManager(
    private val context: Context,
    onWalkingStopped: (() -> Unit)? = null,
    onWalkingStarted: (() -> Unit)? = null,
) {

    val isInVehicle: Boolean = false

    fun start() {}
    fun stop() {}
}