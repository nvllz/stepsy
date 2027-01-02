package com.nvllz.stepsy.ui

import android.app.Activity
import android.os.Bundle
import android.widget.TextView
import androidx.core.view.setPadding
import com.nvllz.stepsy.R

/** Privacy rationale opened by Health Connect from its permission-management UI. */
class HealthConnectRationaleActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val density = resources.displayMetrics.density
        setContentView(
            TextView(this).apply {
                text = getString(R.string.health_connect_rationale_body)
                textSize = 16f
                setPadding((24 * density).toInt())
            },
        )
    }
}
