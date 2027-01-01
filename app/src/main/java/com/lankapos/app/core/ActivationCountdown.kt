package com.lankapos.app.core

import kotlin.math.ceil

/**
 * Pure, JVM-testable 30-day activation countdown & Day-28+ renewal notification policy.
 *
 * Rules:
 * - Super Admin (`isSuperAdmin == true`) and `LIFETIME` plans never expire or show countdown warnings.
 * - When Admin explicitly sets `expiresAt` (e.g. Activate 30d -> `now + 30 days`):
 *   - Counts Day 1/30 through Day 30/30 (`daysRemaining` 30 -> 0).
 *   - After Day 28 (`daysRemaining in 1..2`, i.e., Day 29 & Day 30), triggers a non-blocking top
 *     notification on app entry reminding the shop to renew/activate.
 *   - After Day 30 (`nowMs >= expiresAt`), `isHardExpired = true`.
 * - When `expiresAt == null` on a newly registered ACTIVE account (`createdAt > 0L`):
 *   - Counts Day 1/30 through Day 30/30 from `createdAt` so the user always sees their 30-day cycle.
 *   - After Day 28 (`daysElapsed >= 28`), shows the same non-blocking top notification on app entry
 *     reminding them to activate without blocking ongoing usage until Admin sets an explicit expiry.
 */
data class ActivationCycleInfo(
    val currentDay: Int,
    val totalDays: Int = ActivationCountdown.CYCLE_DAYS,
    val daysRemaining: Int,
    val daysElapsed: Int,
    val cycleStartMs: Long,
    val cycleEndMs: Long,
    val isExpired: Boolean,
    val isHardExpired: Boolean,
    val isDay28Warning: Boolean,
    val isLongTermPlan: Boolean
) {
    /** Compact label for Dashboard header chip & Admin shop cards. */
    fun compactBadgeLabel(): String = when {
        isHardExpired -> "Expired"
        isLongTermPlan -> "${daysRemaining}d left"
        isExpired -> "Day $totalDays/$totalDays • Activate"
        daysRemaining == 1 -> "Day $currentDay/$totalDays • 1d left"
        else -> "Day $currentDay/$totalDays • ${daysRemaining}d left"
    }
}

object ActivationCountdown {
    const val DAY_MS = 86_400_000L
    const val CYCLE_DAYS = 30
    const val WARNING_AFTER_DAYS = 28

    fun thirtyDaysFrom(nowMs: Long = System.currentTimeMillis()): Long =
        nowMs + CYCLE_DAYS * DAY_MS

    fun evaluate(
        status: String,
        plan: String,
        expiresAt: Long?,
        createdAt: Long,
        isSuperAdmin: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): ActivationCycleInfo? {
        if (isSuperAdmin) return null
        if (plan.equals("LIFETIME", ignoreCase = true) && (expiresAt == null || expiresAt <= 0L)) {
            return null
        }

        // Case 1: Explicit expiry set by Admin (e.g., Activate 30d / +30d / +90d / +365d)
        if (expiresAt != null && expiresAt > 0L) {
            val remainingMs = expiresAt - nowMs
            val isHardExpired = remainingMs <= 0L
            val daysRemaining = if (isHardExpired) 0 else ceil(remainingMs.toDouble() / DAY_MS.toDouble()).toInt().coerceAtLeast(1)
            val isLongTerm = daysRemaining > CYCLE_DAYS
            val cycleStartMs = expiresAt - CYCLE_DAYS * DAY_MS
            val rawElapsed = ((nowMs - cycleStartMs).coerceAtLeast(0L) / DAY_MS).toInt()
            val daysElapsed = if (isLongTerm) 0 else rawElapsed.coerceIn(0, CYCLE_DAYS)
            val currentDay = if (isLongTerm) 1 else (daysElapsed + 1).coerceIn(1, CYCLE_DAYS)
            val isWarning = status.equals("ACTIVE", ignoreCase = true) && !isHardExpired && daysRemaining in 1..(CYCLE_DAYS - WARNING_AFTER_DAYS)
            return ActivationCycleInfo(
                currentDay = currentDay,
                totalDays = CYCLE_DAYS,
                daysRemaining = daysRemaining,
                daysElapsed = daysElapsed,
                cycleStartMs = cycleStartMs,
                cycleEndMs = expiresAt,
                isExpired = isHardExpired,
                isHardExpired = isHardExpired,
                isDay28Warning = isWarning,
                isLongTermPlan = isLongTerm
            )
        }

        // Case 2: Active registered account without an explicit expiresAt yet -> count 30 days from createdAt
        if (createdAt > 0L && status.equals("ACTIVE", ignoreCase = true)) {
            val cycleEndMs = createdAt + CYCLE_DAYS * DAY_MS
            val elapsedMs = (nowMs - createdAt).coerceAtLeast(0L)
            val daysElapsed = (elapsedMs / DAY_MS).toInt()
            val remainingMs = cycleEndMs - nowMs
            val isExpired = remainingMs <= 0L
            val daysRemaining = if (isExpired) 0 else ceil(remainingMs.toDouble() / DAY_MS.toDouble()).toInt().coerceAtLeast(1)
            val currentDay = (daysElapsed + 1).coerceIn(1, CYCLE_DAYS)
            val isWarning = daysElapsed >= WARNING_AFTER_DAYS
            return ActivationCycleInfo(
                currentDay = currentDay,
                totalDays = CYCLE_DAYS,
                daysRemaining = daysRemaining,
                daysElapsed = daysElapsed.coerceAtMost(CYCLE_DAYS),
                cycleStartMs = createdAt,
                cycleEndMs = cycleEndMs,
                isExpired = isExpired,
                isHardExpired = false,
                isDay28Warning = isWarning,
                isLongTermPlan = false
            )
        }

        return null
    }
}
