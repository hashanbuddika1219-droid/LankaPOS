package com.lankapos.app

import com.lankapos.app.core.AttendanceAutoCalculator
import com.lankapos.app.core.AttendanceAutoRules
import com.lankapos.app.core.CompanyAttendanceHelpers
import com.lankapos.app.core.CompanyAttendanceMeta
import com.lankapos.app.data.local.TuitionClassEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for the v1.16.0 Automatic Attendance Calculation Engine
 * (3-shift rotating schedules with dot/colon formats, overnight shifts,
 * grace periods, auto Late/Half-Day, Worked Hours, Early-Out, and Auto OT).
 */
class AttendanceAutoCalculatorTest {

    private val factory3Shifts = listOf(
        TuitionClassEntity(id = "d1", shopId = "s1", name = "1 SHIFT", schedule = "6.00 AM - 02.00 PM"),
        TuitionClassEntity(id = "d2", shopId = "s1", name = "SHIFT 2", schedule = "02.00 PM - 10.00 PM"),
        TuitionClassEntity(id = "d3", shopId = "s1", name = "SHIFT 3", schedule = "10.00 PM - 06.00 AM")
    )

    @Test
    fun parsesDotAndColon12hAnd24hShiftFormats() {
        val s1 = AttendanceAutoCalculator.parseShiftSchedule("6.00 AM - 02.00 PM", "d1", "1 SHIFT")
        assertNotNull(s1)
        assertEquals(360, s1!!.startMinutes)
        assertEquals(840, s1.endMinutes)
        assertEquals(480, s1.durationMinutes)
        assertEquals("1 SHIFT (6.00 AM - 02.00 PM)", s1.displayLabel)

        val s3 = AttendanceAutoCalculator.parseShiftSchedule("10.00 PM - 06.00 AM", "d3", "SHIFT 3")
        assertNotNull(s3)
        assertTrue(s3!!.isOvernight)
        assertEquals(1320, s3.startMinutes)
        assertEquals(360, s3.endMinutes)
        assertEquals(480, s3.durationMinutes)

        val s24 = AttendanceAutoCalculator.parseShiftSchedule("08:30 - 17:00", "d4", "Office")
        assertNotNull(s24)
        assertEquals(510, s24!!.startMinutes)
        assertEquals(1020, s24.endMinutes)
        assertEquals(510, s24.durationMinutes)

        // Deduplicates shiftName prefix if rawSchedule already starts with shiftName
        val dedup = AttendanceAutoCalculator.parseShiftSchedule("SHIFT 2 (02.00 PM - 10.00 PM)", "d2", "SHIFT 2")
        assertEquals("SHIFT 2 (02.00 PM - 10.00 PM)", dedup!!.displayLabel)
    }

    @Test
    fun autoDetectsRotating3ShiftsAtAllHoursIncludingEarlyArrivals() {
        val candidates = AttendanceAutoCalculator.buildCandidateShifts(factory3Shifts)
        val rules = AttendanceAutoRules(graceMinutes = 15, halfDayLateMinutes = 120)

        // 05:50 AM -> early arrival for 1 SHIFT (06:00 AM) -> PRESENT, 0 late
        val early1 = AttendanceAutoCalculator.evaluate("05:50", candidateShifts = candidates, rules = rules)
        assertEquals("d1", early1.matchedShift?.deptId)
        assertEquals(CompanyAttendanceHelpers.STATUS_PRESENT, early1.status)
        assertEquals(0, early1.lateMinutes)

        // 06:10 AM -> within 15m grace period of 1 SHIFT -> PRESENT
        val grace1 = AttendanceAutoCalculator.evaluate("06:10", candidateShifts = candidates, rules = rules)
        assertEquals("d1", grace1.matchedShift?.deptId)
        assertEquals(CompanyAttendanceHelpers.STATUS_PRESENT, grace1.status)
        assertEquals(0, grace1.lateMinutes)

        // 06:25 AM -> 25 mins late for 1 SHIFT -> LATE
        val late1 = AttendanceAutoCalculator.evaluate("06:25", candidateShifts = candidates, rules = rules)
        assertEquals("d1", late1.matchedShift?.deptId)
        assertEquals(CompanyAttendanceHelpers.STATUS_LATE, late1.status)
        assertEquals(25, late1.lateMinutes)

        // 14:05 -> 5 mins into SHIFT 2 -> PRESENT
        val onTime2 = AttendanceAutoCalculator.evaluate("14:05", candidateShifts = candidates, rules = rules)
        assertEquals("d2", onTime2.matchedShift?.deptId)
        assertEquals(CompanyAttendanceHelpers.STATUS_PRESENT, onTime2.status)
        assertEquals(0, onTime2.lateMinutes)

        // 18:29 (exact time from user screenshot!) -> SHIFT 2, 269m late -> Auto HALF_DAY
        val veryLate2 = AttendanceAutoCalculator.evaluate("18:29", candidateShifts = candidates, rules = rules)
        assertEquals("d2", veryLate2.matchedShift?.deptId)
        assertEquals(CompanyAttendanceHelpers.STATUS_HALF_DAY, veryLate2.status)
        assertEquals(269, veryLate2.lateMinutes)

        // 21:50 -> early arrival for SHIFT 3 (10.00 PM) -> PRESENT
        val early3 = AttendanceAutoCalculator.evaluate("21:50", candidateShifts = candidates, rules = rules)
        assertEquals("d3", early3.matchedShift?.deptId)
        assertEquals(CompanyAttendanceHelpers.STATUS_PRESENT, early3.status)
        assertEquals(0, early3.lateMinutes)

        // 01:30 AM -> 3h 30m late into overnight SHIFT 3 -> HALF_DAY
        val overnightLate3 = AttendanceAutoCalculator.evaluate("01:30", candidateShifts = candidates, rules = rules)
        assertEquals("d3", overnightLate3.matchedShift?.deptId)
        assertEquals(CompanyAttendanceHelpers.STATUS_HALF_DAY, overnightLate3.status)
        assertEquals(210, overnightLate3.lateMinutes)
    }

    @Test
    fun autoCalculatesWorkedHoursShortShiftHalfDayAndOvertime() {
        val candidates = AttendanceAutoCalculator.buildCandidateShifts(factory3Shifts)
        val rules = AttendanceAutoRules(graceMinutes = 15, halfDayLateMinutes = 120, minFullDayWorkPercent = 60, otGraceMinutes = 15)

        // Exact 8h shift: 06:00 -> 14:00 = PRESENT, 480m worked, 0 OT
        val exact = AttendanceAutoCalculator.evaluate("06:00", "14:00", candidateShifts = candidates, rules = rules)
        assertEquals(CompanyAttendanceHelpers.STATUS_PRESENT, exact.status)
        assertEquals(480, exact.workedMinutes)
        assertEquals(0.0, exact.otHours, 0.01)

        // Overtime on SHIFT 2: 14:00 -> 23:30 = PRESENT, 570m worked, 1.5h OT
        val otDay = AttendanceAutoCalculator.evaluate("14:00", "23:30", candidateShifts = candidates, rules = rules)
        assertEquals("d2", otDay.matchedShift?.deptId)
        assertEquals(CompanyAttendanceHelpers.STATUS_PRESENT, otDay.status)
        assertEquals(570, otDay.workedMinutes)
        assertEquals(1.5, otDay.otHours, 0.01)

        // Overnight Overtime on SHIFT 3: 22:00 -> 07:30 = PRESENT, 570m worked, 1.5h OT
        val otNight = AttendanceAutoCalculator.evaluate("22:00", "07:30", candidateShifts = candidates, rules = rules)
        assertEquals("d3", otNight.matchedShift?.deptId)
        assertEquals(CompanyAttendanceHelpers.STATUS_PRESENT, otNight.status)
        assertEquals(570, otNight.workedMinutes)
        assertEquals(1.5, otNight.otHours, 0.01)

        // Short shift checkout: 06:00 -> 09:00 = 180m (< 60% of 480m = 288m) -> Auto HALF_DAY + Early Out 300m
        val shortShift = AttendanceAutoCalculator.evaluate("06:00", "09:00", candidateShifts = candidates, rules = rules)
        assertEquals(CompanyAttendanceHelpers.STATUS_HALF_DAY, shortShift.status)
        assertEquals(180, shortShift.workedMinutes)
        assertEquals(300, shortShift.earlyOutMinutes)
        assertEquals(0.0, shortShift.otHours, 0.01)

        // Late arrival staying slightly past shift end should NOT earn fake OT if total worked <= 480m
        val lateNoFakeOt = AttendanceAutoCalculator.evaluate("06:40", "14:30", candidateShifts = candidates, rules = rules)
        assertEquals(CompanyAttendanceHelpers.STATUS_LATE, lateNoFakeOt.status)
        assertEquals(40, lateNoFakeOt.lateMinutes)
        assertEquals(470, lateNoFakeOt.workedMinutes)
        assertEquals(0.0, lateNoFakeOt.otHours, 0.01)
    }

    @Test
    fun companyAttendanceMetaRoundTripAndSummaryTotals() {
        val orig = CompanyAttendanceMeta(
            checkIn = "14:25",
            checkOut = "23:30",
            otHours = 1.1,
            remark = "Face ID",
            shiftNo = 1,
            shiftLabel = "SHIFT 2 (02.00 PM - 10.00 PM)",
            lateMinutes = 25,
            workedMinutes = 545,
            earlyOutMinutes = 0,
            autoCalculated = true
        )
        val encoded = CompanyAttendanceHelpers.encodeMeta(orig)
        val decoded = CompanyAttendanceHelpers.parseMeta(encoded)
        assertEquals(orig.checkIn, decoded.checkIn)
        assertEquals(orig.checkOut, decoded.checkOut)
        assertEquals(orig.otHours, decoded.otHours, 0.01)
        assertEquals(orig.shiftLabel, decoded.shiftLabel)
        assertEquals(25, decoded.lateMinutes)
        assertEquals(545, decoded.workedMinutes)
        assertEquals(0, decoded.earlyOutMinutes)
        assertTrue(decoded.autoCalculated)

        val summary = CompanyAttendanceHelpers.summarizeRecords(
            listOf(
                CompanyAttendanceHelpers.STATUS_LATE to encoded,
                CompanyAttendanceHelpers.STATUS_PRESENT to CompanyAttendanceHelpers.encodeMeta(
                    CompanyAttendanceMeta(checkIn = "06:00", checkOut = "14:00", workedMinutes = 480, autoCalculated = true)
                )
            )
        )
        assertEquals(2, summary.totalShiftsWorked)
        assertEquals(25, summary.totalLateMinutes)
        assertEquals(1025, summary.totalWorkedMinutes)
        assertEquals(1.1, summary.totalOtHours, 0.01)
    }
}
