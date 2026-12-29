package com.lankapos.app.core

import com.lankapos.app.data.local.TuitionClassEntity
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Configurable company attendance auto-calculation rules (persisted in AppPreferences).
 */
data class AttendanceAutoRules(
    /** Minutes after shift start still considered On-Time (Present). Default: 15 min. */
    val graceMinutes: Int = 15,
    /** Minutes late after shift start that automatically upgrades status to Half-Day. Default: 120 min (2h). */
    val halfDayLateMinutes: Int = 120,
    /** Minimum worked percentage of scheduled shift duration required for full Present/Late day. Default: 60%. */
    val minFullDayWorkPercent: Int = 60,
    /** Extra minutes past shift end/duration before Overtime (OT) starts counting. Default: 15 min. */
    val otGraceMinutes: Int = 15,
    /** Minutes before shift start that an early arrival is matched to the upcoming shift. Default: 90 min. */
    val earlyArrivalWindowMinutes: Int = 90
)

/**
 * Parsed shift time window in minutes since midnight [0..1439].
 * Properly supports cross-midnight / overnight shifts (e.g. 10.00 PM - 06.00 AM).
 */
data class ParsedShiftWindow(
    val deptId: String = "",
    val shiftName: String = "",
    val rawSchedule: String = "",
    val startMinutes: Int,
    val endMinutes: Int
) {
    val isOvernight: Boolean get() = endMinutes <= startMinutes
    val durationMinutes: Int
        get() = if (isOvernight) (1440 - startMinutes) + endMinutes else (endMinutes - startMinutes)

    val displayLabel: String
        get() = when {
            shiftName.isNotBlank() && rawSchedule.isNotBlank() -> {
                if (rawSchedule.startsWith(shiftName, ignoreCase = true)) rawSchedule
                else "$shiftName ($rawSchedule)"
            }
            rawSchedule.isNotBlank() -> rawSchedule
            else -> shiftName
        }
}

data class AutoAttendanceEvaluation(
    val matchedShift: ParsedShiftWindow?,
    val status: String,
    val lateMinutes: Int = 0,
    val workedMinutes: Int = 0,
    val earlyOutMinutes: Int = 0,
    val otHours: Double = 0.0,
    val summaryReason: String = ""
)

/**
 * Real-world HR / Biometric Attendance Auto-Calculation Engine.
 *
 * - Parses any shift format (`6.00 AM - 02.00 PM`, `02:00 PM - 10:00 PM`, `10.00 PM - 06.00 AM`,
 *   `08:30 - 17:00`, `Day Shift (07:00 AM - 07:00 PM)`).
 * - Automatically detects the active/matching shift at check-in (prioritizing upcoming shift starts
 *   within early-arrival window, then active shift windows, handling overnight wrap-around cleanly).
 * - Automatically determines Present / Late / Half-Day, exact Late Minutes, Worked Hours,
 *   Early-Out Minutes, and Overtime (OT) hours on both Check-In and Check-Out.
 * - 100% pure Kotlin & JVM unit-testable.
 */
object AttendanceAutoCalculator {

    private val TIME_TOKEN_REGEX = Regex(
        """(\d{1,2})\s*[:.]\s*(\d{2})\s*(AM|PM|am|pm)?|(\d{1,2})\s*(AM|PM|am|pm)"""
    )

    /** Parses a single clock string like "08:30", "18:29", "6.00 AM", "02.00 PM", "10 PM" into minutes [0..1439]. */
    fun parseClockToMinutes(raw: String?): Int? {
        val clean = raw?.trim().orEmpty()
        if (clean.isEmpty()) return null
        val m = TIME_TOKEN_REGEX.find(clean) ?: return null
        return matchToMinutes(m)
    }

    private fun matchToMinutes(m: MatchResult): Int? {
        val h: Int
        val min: Int
        val ampm: String
        if (m.groupValues[1].isNotEmpty()) {
            h = m.groupValues[1].toIntOrNull() ?: return null
            min = m.groupValues[2].toIntOrNull() ?: return null
            ampm = m.groupValues[3].uppercase()
        } else {
            h = m.groupValues[4].toIntOrNull() ?: return null
            min = 0
            ampm = m.groupValues[5].uppercase()
        }
        if (min !in 0..59) return null
        val hour24 = when {
            ampm == "AM" -> {
                if (h !in 1..12) return null
                if (h == 12) 0 else h
            }
            ampm == "PM" -> {
                if (h !in 1..12) return null
                if (h == 12) 12 else h + 12
            }
            else -> {
                if (h !in 0..23) return null
                h
            }
        }
        return hour24 * 60 + min
    }

    /** Parses a shift schedule string like "6.00 AM - 02.00 PM" or "Night Shift (10:00 PM - 06:00 AM)". */
    fun parseShiftSchedule(
        schedule: String?,
        deptId: String = "",
        shiftName: String = ""
    ): ParsedShiftWindow? {
        val raw = schedule?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val matches = TIME_TOKEN_REGEX.findAll(raw).toList()
        if (matches.size < 2) return null
        val start = matchToMinutes(matches[0]) ?: return null
        val end = matchToMinutes(matches[1]) ?: return null
        if (start == end) return null
        return ParsedShiftWindow(
            deptId = deptId,
            shiftName = shiftName.trim(),
            rawSchedule = raw,
            startMinutes = start,
            endMinutes = end
        )
    }

    /** Builds candidate shift windows from company departments + custom saved shifts. */
    fun buildCandidateShifts(
        departments: List<TuitionClassEntity>,
        customShifts: List<String> = emptyList(),
        preferredDeptIds: Set<String> = emptySet()
    ): List<ParsedShiftWindow> {
        val fromDepts = departments.mapNotNull { d ->
            parseShiftSchedule(d.schedule, deptId = d.id, shiftName = d.name)
                ?: parseShiftSchedule(d.name, deptId = d.id, shiftName = d.name)
        }
        if (preferredDeptIds.isNotEmpty()) {
            val preferred = fromDepts.filter { it.deptId in preferredDeptIds }
            if (preferred.isNotEmpty()) return preferred + fromDepts.filter { it.deptId !in preferredDeptIds }
        }
        if (fromDepts.isNotEmpty()) return fromDepts
        val fromCustom = customShifts.mapNotNull { s -> parseShiftSchedule(s, shiftName = "") }
        if (fromCustom.isNotEmpty()) return fromCustom
        return listOfNotNull(parseShiftSchedule(BusinessProfileCatalog.COMPANY_SHIFTS.first()))
    }

    /** Circular signed delta (checkMin - refMin) normalized to [-720..+720] minutes. */
    internal fun circularDeltaMinutes(checkMin: Int, refMin: Int): Int {
        var diff = (checkMin - refMin) % 1440
        if (diff > 720) diff -= 1440
        if (diff < -720) diff += 1440
        return diff
    }

    /** Forward positive minutes elapsed from startMin to endMin (handles overnight wrap-around). */
    internal fun forwardMinutes(startMin: Int, endMin: Int): Int {
        val diff = (endMin - startMin) % 1440
        return if (diff < 0) diff + 1440 else diff
    }

    /**
     * Automatically detects the best matching shift for a given [checkInMinutes] (0..1439).
     *
     * Priority:
     * 1. Upcoming shift whose start is within [rules.earlyArrivalWindowMinutes] ahead (early arrival, e.g. 05:45 -> 06:00 shift!).
     * 2. Active shift where [checkInMinutes] is inside `[start, end)` (e.g. 18:29 -> 02:00 PM - 10:00 PM SHIFT 2!).
     * 3. Closest shift start time if outside all windows.
     */
    fun detectBestShift(
        checkInMinutes: Int,
        candidates: List<ParsedShiftWindow>,
        rules: AttendanceAutoRules = AttendanceAutoRules()
    ): ParsedShiftWindow? {
        if (candidates.isEmpty()) return null
        if (candidates.size == 1) return candidates.first()

        val earlyWin = rules.earlyArrivalWindowMinutes.coerceIn(15, 180)

        // 1. Check upcoming shift starts within early arrival window (e.g., 5:45 AM for 6:00 AM shift, or 9:45 PM for 10:00 PM shift)
        val upcomingMatches = candidates.mapNotNull { sh ->
            val delta = circularDeltaMinutes(checkInMinutes, sh.startMinutes)
            if (delta in -earlyWin..0) sh to abs(delta) else null
        }
        if (upcomingMatches.isNotEmpty()) {
            return upcomingMatches.minByOrNull { it.second }?.first
        }

        // 2. Check active shift windows: checkIn falls after start and before end
        val activeMatches = candidates.mapNotNull { sh ->
            val afterStart = forwardMinutes(sh.startMinutes, checkInMinutes)
            if (afterStart in 0 until sh.durationMinutes) sh to afterStart else null
        }
        if (activeMatches.isNotEmpty()) {
            // Pick the shift that started most recently (smallest afterStart)
            return activeMatches.minByOrNull { it.second }?.first
        }

        // 3. Fallback: nearest shift start
        return candidates.minByOrNull { sh -> abs(circularDeltaMinutes(checkInMinutes, sh.startMinutes)) }
    }

    /**
     * Evaluates Check-In and optional Check-Out times against the matched (or specified) shift
     * to automatically compute Status (PRESENT / LATE / HALF_DAY), Late Minutes, Worked Minutes,
     * Early-Out Minutes, and Overtime (OT) Hours!
     */
    fun evaluate(
        checkInHHmm: String,
        checkOutHHmm: String = "",
        explicitShift: ParsedShiftWindow? = null,
        candidateShifts: List<ParsedShiftWindow> = emptyList(),
        rules: AttendanceAutoRules = AttendanceAutoRules()
    ): AutoAttendanceEvaluation {
        val inMin = parseClockToMinutes(checkInHHmm)
            ?: return AutoAttendanceEvaluation(
                matchedShift = explicitShift,
                status = CompanyAttendanceHelpers.STATUS_PRESENT,
                summaryReason = "Manual check-in"
            )

        val shift = explicitShift ?: detectBestShift(inMin, candidateShifts, rules)
        if (shift == null) {
            // Still compute worked hours if checkOut is provided
            val outMin = parseClockToMinutes(checkOutHHmm)
            val worked = if (outMin != null) forwardMinutes(inMin, outMin) else 0
            return AutoAttendanceEvaluation(
                matchedShift = null,
                status = CompanyAttendanceHelpers.STATUS_PRESENT,
                workedMinutes = worked,
                summaryReason = if (worked > 0) "Worked ${formatDuration(worked)}" else "On time"
            )
        }

        // Compute late minutes relative to shift start
        val rawDelta = circularDeltaMinutes(inMin, shift.startMinutes)
        val minutesAfterStart = if (rawDelta in -rules.earlyArrivalWindowMinutes..0) {
            0
        } else if (rawDelta > 0) {
            rawDelta
        } else {
            // Could be late into an overnight shift past midnight
            val fwd = forwardMinutes(shift.startMinutes, inMin)
            if (fwd < shift.durationMinutes) fwd else 0
        }

        val lateMins = if (minutesAfterStart > rules.graceMinutes) minutesAfterStart else 0
        val effectiveHalfLateThreshold = minOf(
            rules.halfDayLateMinutes.coerceAtLeast(rules.graceMinutes + 15),
            (shift.durationMinutes * 0.45).roundToInt().coerceAtLeast(60)
        )

        val checkInStatus = when {
            minutesAfterStart >= effectiveHalfLateThreshold -> CompanyAttendanceHelpers.STATUS_HALF_DAY
            minutesAfterStart > rules.graceMinutes -> CompanyAttendanceHelpers.STATUS_LATE
            else -> CompanyAttendanceHelpers.STATUS_PRESENT
        }

        val outMin = parseClockToMinutes(checkOutHHmm)
        if (outMin == null) {
            val reason = when (checkInStatus) {
                CompanyAttendanceHelpers.STATUS_HALF_DAY -> "Late ${formatDuration(lateMins)} -> Auto Half Day"
                CompanyAttendanceHelpers.STATUS_LATE -> "Late ${formatDuration(lateMins)}"
                else -> "On time"
            }
            return AutoAttendanceEvaluation(
                matchedShift = shift,
                status = checkInStatus,
                lateMinutes = lateMins,
                summaryReason = reason
            )
        }

        // Check-Out provided -> compute exact worked duration, Early-Out, Half-Day re-check, and Auto OT!
        val workedMins = forwardMinutes(inMin, outMin).let { if (it == 0) 0 else it }
        val minFullDayMins = ((shift.durationMinutes * rules.minFullDayWorkPercent.coerceIn(30, 90)) / 100.0).roundToInt()

        // Early-out minutes relative to scheduled shift end (if left before shift end)
        val outFromStart = forwardMinutes(shift.startMinutes, outMin)
        val earlyOutMins = if (outFromStart < shift.durationMinutes && workedMins < shift.durationMinutes) {
            (shift.durationMinutes - outFromStart).coerceAtLeast(0)
        } else 0

        // Auto OT: worked beyond scheduled shift duration + OT grace threshold (rounded cleanly to 0.5h or 0.1h)
        val extraFromDuration = (workedMins - shift.durationMinutes).coerceAtLeast(0)
        val extraPastEnd = if (outFromStart > shift.durationMinutes && outFromStart <= shift.durationMinutes + 720) {
            outFromStart - shift.durationMinutes
        } else 0
        // Only grant OT when the employee actually worked MORE than their full shift duration (prevents late arrivals getting fake OT!)
        val effectiveExtraMins = minOf(extraFromDuration, maxOf(extraFromDuration, extraPastEnd))
        val otHours = if (effectiveExtraMins >= rules.otGraceMinutes.coerceAtLeast(5)) {
            ((effectiveExtraMins / 60.0) * 10.0).roundToInt() / 10.0
        } else 0.0

        val finalStatus = when {
            workedMins in 1 until minFullDayMins -> CompanyAttendanceHelpers.STATUS_HALF_DAY
            checkInStatus == CompanyAttendanceHelpers.STATUS_HALF_DAY -> CompanyAttendanceHelpers.STATUS_HALF_DAY
            checkInStatus == CompanyAttendanceHelpers.STATUS_LATE -> CompanyAttendanceHelpers.STATUS_LATE
            else -> CompanyAttendanceHelpers.STATUS_PRESENT
        }

        val reasonParts = buildList {
            if (lateMins > 0) add("Late ${formatDuration(lateMins)}")
            if (workedMins > 0) add("Worked ${formatDuration(workedMins)}")
            if (otHours > 0.0) add("OT ${CompanyAttendanceHelpers.formatHours(otHours)}h")
            if (finalStatus == CompanyAttendanceHelpers.STATUS_HALF_DAY && workedMins in 1 until minFullDayMins) {
                add("Short shift -> Half Day")
            }
        }

        return AutoAttendanceEvaluation(
            matchedShift = shift,
            status = finalStatus,
            lateMinutes = lateMins,
            workedMinutes = workedMins,
            earlyOutMinutes = earlyOutMins,
            otHours = otHours,
            summaryReason = reasonParts.joinToString(" • ").ifBlank { "On time" }
        )
    }

    /**
     * Returns true if a shift window on [dateKey] has completely ended relative to [nowMillis],
     * useful for 1-tap "Auto-Mark Absent for Ended Shifts".
     */
    fun hasShiftEnded(shift: ParsedShiftWindow, nowMinutesOfDay: Int): Boolean {
        return if (!shift.isOvernight) {
            nowMinutesOfDay >= shift.endMinutes
        } else {
            // Overnight shift (e.g. 22:00 - 06:00) ends in the morning of the next day; on the same day it hasn't ended yet
            false
        }
    }

    fun formatDuration(totalMinutes: Int): String {
        val m = totalMinutes.coerceAtLeast(0)
        val hrs = m / 60
        val rem = m % 60
        return when {
            hrs == 0 -> "${rem}m"
            rem == 0 -> "${hrs}h"
            else -> "${hrs}h ${rem}m"
        }
    }
}
