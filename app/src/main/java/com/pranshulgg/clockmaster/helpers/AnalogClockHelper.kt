package com.pranshulgg.clockmaster.helpers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.sin

data class ClockHandAngles(
    val hourAngleDegrees: Float,
    val minuteAngleDegrees: Float
)

/**
 * Computes clockwise analog clock hand angles in degrees where 0 degrees is 12 o'clock.
 */
fun calculateClockHandAngles(hour: Int, minute: Int): ClockHandAngles {
    val normalizedHour = Math.floorMod(hour, 12)
    val hourAngle = normalizedHour * 30f + minute * 0.5f
    val minuteAngle = minute * 6f
    return ClockHandAngles(
        hourAngleDegrees = hourAngle,
        minuteAngleDegrees = minuteAngle
    )
}

/**
 * Converts a clockwise clock angle (0 degrees = 12 o'clock) into a Canvas endpoint [Offset].
 */
fun clockHandEndOffset(center: Offset, length: Float, angleDegrees: Float): Offset {
    val angleRad = Math.toRadians((angleDegrees - 90f).toDouble())
    return Offset(
        x = center.x + (length * cos(angleRad)).toFloat(),
        y = center.y + (length * sin(angleRad)).toFloat()
    )
}

/**
 * Observes system time changes via [Intent.ACTION_TIME_TICK], [Intent.ACTION_TIME_CHANGED],
 * and [Intent.ACTION_TIMEZONE_CHANGED] while the composable is visible, refreshing immediately
 * on lifecycle resume. Optionally ticks every second when [includeSeconds] is true.
 */
@Composable
fun rememberClockMillis(includeSeconds: Boolean = false): State<Long> {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentMillis = remember { mutableLongStateOf(System.currentTimeMillis()) }

    DisposableEffect(context, lifecycleOwner) {
        var isReceiverRegistered = false
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                currentMillis.longValue = System.currentTimeMillis()
            }
        }

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }

        fun registerIfNeeded() {
            if (!isReceiverRegistered) {
                ContextCompat.registerReceiver(
                    context,
                    receiver,
                    filter,
                    ContextCompat.RECEIVER_NOT_EXPORTED
                )
                isReceiverRegistered = true
            }
        }

        fun unregisterIfNeeded() {
            if (isReceiverRegistered) {
                try {
                    context.unregisterReceiver(receiver)
                } catch (_: IllegalArgumentException) {
                    // Already unregistered
                }
                isReceiverRegistered = false
            }
        }

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> registerIfNeeded()
                Lifecycle.Event.ON_RESUME -> {
                    registerIfNeeded()
                    currentMillis.longValue = System.currentTimeMillis()
                }
                Lifecycle.Event.ON_STOP -> unregisterIfNeeded()
                else -> Unit
            }
        }

        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            registerIfNeeded()
            currentMillis.longValue = System.currentTimeMillis()
        }
        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            unregisterIfNeeded()
        }
    }

    if (includeSeconds) {
        LaunchedEffect(Unit) {
            while (true) {
                val now = System.currentTimeMillis()
                currentMillis.longValue = now
                delay(1000L - (now % 1000L))
            }
        }
    }

    return currentMillis
}
