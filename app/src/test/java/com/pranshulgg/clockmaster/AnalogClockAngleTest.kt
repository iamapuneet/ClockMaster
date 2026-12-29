package com.pranshulgg.clockmaster

import androidx.compose.ui.geometry.Offset
import com.pranshulgg.clockmaster.helpers.calculateClockHandAngles
import com.pranshulgg.clockmaster.helpers.clockHandEndOffset
import org.junit.Assert.assertEquals
import org.junit.Test

class AnalogClockAngleTest {

    private val delta = 0.001f

    @Test
    fun `12_00 produces 0 deg hour and 0 deg minute`() {
        val angles = calculateClockHandAngles(hour = 12, minute = 0)
        assertEquals(0f, angles.hourAngleDegrees, delta)
        assertEquals(0f, angles.minuteAngleDegrees, delta)
    }

    @Test
    fun `3_00 produces 90 deg hour and 0 deg minute`() {
        val angles = calculateClockHandAngles(hour = 3, minute = 0)
        assertEquals(90f, angles.hourAngleDegrees, delta)
        assertEquals(0f, angles.minuteAngleDegrees, delta)
    }

    @Test
    fun `6_30 produces 195 deg hour and 180 deg minute`() {
        val angles = calculateClockHandAngles(hour = 6, minute = 30)
        assertEquals(195f, angles.hourAngleDegrees, delta)
        assertEquals(180f, angles.minuteAngleDegrees, delta)
    }

    @Test
    fun `9_15 produces 277_5 deg hour and 90 deg minute`() {
        val angles = calculateClockHandAngles(hour = 9, minute = 15)
        assertEquals(277.5f, angles.hourAngleDegrees, delta)
        assertEquals(90f, angles.minuteAngleDegrees, delta)
    }

    @Test
    fun `12_45 produces 22_5 deg hour and 270 deg minute`() {
        val angles = calculateClockHandAngles(hour = 12, minute = 45)
        assertEquals(22.5f, angles.hourAngleDegrees, delta)
        assertEquals(270f, angles.minuteAngleDegrees, delta)
    }

    @Test
    fun `23_59 produces 359_5 deg hour and 354 deg minute`() {
        val angles = calculateClockHandAngles(hour = 23, minute = 59)
        assertEquals(359.5f, angles.hourAngleDegrees, delta)
        assertEquals(354f, angles.minuteAngleDegrees, delta)
    }

    @Test
    fun `clockHandEndOffset maps cardinal clockwise angles correctly`() {
        val center = Offset(100f, 100f)
        val length = 50f

        val twelve = clockHandEndOffset(center, length, 0f)
        assertEquals(100f, twelve.x, delta)
        assertEquals(50f, twelve.y, delta)

        val three = clockHandEndOffset(center, length, 90f)
        assertEquals(150f, three.x, delta)
        assertEquals(100f, three.y, delta)

        val six = clockHandEndOffset(center, length, 180f)
        assertEquals(100f, six.x, delta)
        assertEquals(150f, six.y, delta)

        val nine = clockHandEndOffset(center, length, 270f)
        assertEquals(50f, nine.x, delta)
        assertEquals(100f, nine.y, delta)
    }
}
