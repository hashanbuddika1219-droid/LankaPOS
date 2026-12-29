package com.lankapos.app.core

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.sqrt

/**
 * Pure-Kotlin On-Device Face ID Attendance Engine.
 *
 * - Stores lightweight, normalized 128-dim facial geometry + aligned luminance descriptors
 *   strictly on-device under `filesDir/face_profiles/<shopId>.json` (zero cloud image upload,
 *   zero DB schema migration).
 * - Cosine similarity matching with clear threshold and margin checks to prevent false positives.
 * - Strict `FaceIdCooldownGuard` prevents duplicate/accidental re-scans within the cooldown window.
 * - 100% JVM unit-testable (no Android framework dependencies in core math/guard).
 */
data class FaceProfileRecord(
    val employeeId: String,
    val empCode: String,
    val employeeName: String,
    val descriptors: List<FloatArray>,
    val updatedAt: Long = System.currentTimeMillis()
)

data class FaceMatchResult(
    val employeeId: String,
    val empCode: String,
    val employeeName: String,
    val confidence: Float
)

data class CooldownCheckResult(
    val allowed: Boolean,
    val remainingSeconds: Long = 0L,
    val reason: String = ""
)

object FaceIdMath {
    const val DESCRIPTOR_SIZE = 128
    const val DEFAULT_MATCH_THRESHOLD = 0.84f
    const val MIN_SECOND_BEST_MARGIN = 0.035f

    /** L2-normalizes a descriptor vector in-place / returning a unit-length copy. */
    fun l2Normalize(vec: FloatArray): FloatArray {
        var sumSq = 0.0
        for (v in vec) sumSq += v.toDouble() * v.toDouble()
        val norm = sqrt(sumSq).toFloat()
        if (norm <= 1e-6f) return FloatArray(vec.size)
        return FloatArray(vec.size) { i -> vec[i] / norm }
    }

    /** Cosine similarity in [-1f, 1f] between two equal-length descriptor vectors. */
    fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        if (a.isEmpty() || a.size != b.size) return 0f
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in a.indices) {
            val av = a[i].toDouble()
            val bv = b[i].toDouble()
            dot += av * bv
            normA += av * av
            normB += bv * bv
        }
        val denom = sqrt(normA) * sqrt(normB)
        return if (denom <= 1e-9) 0f else (dot / denom).toFloat().coerceIn(-1f, 1f)
    }

    /** Averages multiple enrollment frames into a single normalized centroid descriptor. */
    fun averageDescriptors(samples: List<FloatArray>): FloatArray {
        val valid = samples.filter { it.isNotEmpty() }
        if (valid.isEmpty()) return FloatArray(DESCRIPTOR_SIZE)
        val dim = valid.first().size
        val acc = FloatArray(dim)
        var count = 0
        for (s in valid) {
            if (s.size == dim) {
                val n = l2Normalize(s)
                for (i in 0 until dim) acc[i] += n[i]
                count++
            }
        }
        if (count == 0) return FloatArray(dim)
        for (i in 0 until dim) acc[i] /= count.toFloat()
        return l2Normalize(acc)
    }

    /**
     * Builds a 128-dim aligned facial descriptor from:
     *  - 64 normalized local-contrast (mean-zero) grayscale luminance features on an 8x8 cropped face grid
     *  - 48 horizontal + vertical Sobel-like gradient edge features on the 8x8 grid
     *  - 16 normalized facial landmark geometry ratios (inter-ocular, nose-to-eyes, mouth width, jaw ratios)
     *
     * Fast (<1ms on mobile CPU) and robust to moderate brightness changes.
     */
    fun buildDescriptorFromGridAndRatios(
        grid8x8: FloatArray,
        landmarkRatios16: FloatArray
    ): FloatArray {
        require(grid8x8.size == 64) { "Expected 64 grid cells (8x8)" }
        val out = FloatArray(DESCRIPTOR_SIZE)

        // 1. Zero-mean, unit-variance luminance grid (dims 0..63)
        var mean = 0f
        for (v in grid8x8) mean += v
        mean /= 64f
        var variance = 0f
        for (v in grid8x8) {
            val d = v - mean
            variance += d * d
        }
        val std = sqrt((variance / 64f).toDouble()).toFloat().coerceAtLeast(1e-3f)
        for (i in 0 until 64) {
            out[i] = ((grid8x8[i] - mean) / std) * 0.85f
        }

        // 2. Local gradient structure features (dims 64..111 -> 48 gradient diffs)
        var gIdx = 64
        for (r in 1..6) {
            for (c in 1..4) {
                val dx = (grid8x8[r * 8 + (c + 1)] - grid8x8[r * 8 + (c - 1)]) / std
                val dy = (grid8x8[(r + 1) * 8 + c] - grid8x8[(r - 1) * 8 + c]) / std
                if (gIdx < 112) out[gIdx++] = dx * 0.9f
                if (gIdx < 112) out[gIdx++] = dy * 0.9f
            }
        }

        // 3. Facial landmark geometry ratios (dims 112..127 -> strong geometric identity signal)
        for (i in 0 until 16) {
            val rv = if (i < landmarkRatios16.size) landmarkRatios16[i] else 0f
            out[112 + i] = rv * 1.6f
        }

        return l2Normalize(out)
    }

    /**
     * Matches a live probe descriptor against enrolled employee profiles.
     * Requires both >= [threshold] AND a clear margin over the runner-up when >=2 profiles exist.
     */
    fun matchBestProfile(
        probe: FloatArray,
        profiles: List<FaceProfileRecord>,
        threshold: Float = DEFAULT_MATCH_THRESHOLD,
        minMargin: Float = MIN_SECOND_BEST_MARGIN
    ): FaceMatchResult? {
        if (probe.isEmpty() || profiles.isEmpty()) return null
        val normProbe = l2Normalize(probe)

        var bestProfile: FaceProfileRecord? = null
        var bestScore = -1f
        var secondScore = -1f

        for (profile in profiles) {
            if (profile.descriptors.isEmpty()) continue
            val profileBest = profile.descriptors.maxOf { cosineSimilarity(normProbe, it) }
            if (profileBest > bestScore) {
                secondScore = bestScore
                bestScore = profileBest
                bestProfile = profile
            } else if (profileBest > secondScore) {
                secondScore = profileBest
            }
        }

        val winner = bestProfile ?: return null
        if (bestScore < threshold) return null
        if (profiles.size >= 2 && (bestScore - secondScore) < minMargin) return null

        return FaceMatchResult(
            employeeId = winner.employeeId,
            empCode = winner.empCode,
            employeeName = winner.employeeName,
            confidence = bestScore.coerceIn(0f, 1f)
        )
    }
}

/**
 * Strict duplicate-prevention & cooldown guard for Face ID and QR attendance scanning.
 * Prevents accidental rapid re-marks for the same employee within [cooldownMs] (default 60s).
 */
class FaceIdCooldownGuard(
    private val cooldownMs: Long = 60_000L
) {
    private val lastMarkedAtMs = mutableMapOf<String, Long>()

    @Synchronized
    fun canMark(employeeId: String, nowMs: Long = System.currentTimeMillis()): CooldownCheckResult {
        val last = lastMarkedAtMs[employeeId] ?: return CooldownCheckResult(allowed = true)
        val elapsed = nowMs - last
        if (elapsed >= cooldownMs) {
            return CooldownCheckResult(allowed = true)
        }
        val remainingSec = ((cooldownMs - elapsed + 999L) / 1000L).coerceAtLeast(1L)
        return CooldownCheckResult(
            allowed = false,
            remainingSeconds = remainingSec,
            reason = "Already marked — wait ${remainingSec}s to prevent duplicate entry"
        )
    }

    @Synchronized
    fun recordMarked(employeeId: String, nowMs: Long = System.currentTimeMillis()) {
        lastMarkedAtMs[employeeId] = nowMs
    }

    @Synchronized
    fun clear() {
        lastMarkedAtMs.clear()
    }
}

/**
 * Lightweight JSON persistence for enrolled Face ID descriptors in `filesDir/face_profiles/<shopId>.json`.
 */
object FaceIdProfileStore {
    private fun fileForShop(baseDir: File, shopId: String): File {
        val safeId = shopId.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "default_shop" }
        val dir = File(baseDir, "face_profiles").apply { mkdirs() }
        return File(dir, "$safeId.json")
    }

    fun loadProfiles(baseDir: File, shopId: String): List<FaceProfileRecord> {
        val file = fileForShop(baseDir, shopId)
        if (!file.exists()) return emptyList()
        return runCatching {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val arr = root.optJSONArray("profiles") ?: return emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val empId = o.optString("employeeId").trim()
                    if (empId.isEmpty()) continue
                    val descArr = o.optJSONArray("descriptors") ?: continue
                    val descriptors = buildList {
                        for (j in 0 until descArr.length()) {
                            val vecArr = descArr.optJSONArray(j) ?: continue
                            val vec = FloatArray(vecArr.length()) { k -> vecArr.optDouble(k, 0.0).toFloat() }
                            if (vec.isNotEmpty()) add(FaceIdMath.l2Normalize(vec))
                        }
                    }
                    if (descriptors.isNotEmpty()) {
                        add(
                            FaceProfileRecord(
                                employeeId = empId,
                                empCode = o.optString("empCode"),
                                employeeName = o.optString("employeeName"),
                                descriptors = descriptors,
                                updatedAt = o.optLong("updatedAt", 0L)
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveProfile(baseDir: File, shopId: String, profile: FaceProfileRecord): List<FaceProfileRecord> {
        val current = loadProfiles(baseDir, shopId).filterNot { it.employeeId == profile.employeeId }.toMutableList()
        val normalized = profile.copy(
            descriptors = profile.descriptors.map { FaceIdMath.l2Normalize(it) },
            updatedAt = System.currentTimeMillis()
        )
        current.add(normalized)
        persistAll(baseDir, shopId, current)
        return current
    }

    fun deleteProfile(baseDir: File, shopId: String, employeeId: String): List<FaceProfileRecord> {
        val updated = loadProfiles(baseDir, shopId).filterNot { it.employeeId == employeeId }
        persistAll(baseDir, shopId, updated)
        return updated
    }

    private fun persistAll(baseDir: File, shopId: String, profiles: List<FaceProfileRecord>) {
        val file = fileForShop(baseDir, shopId)
        val arr = JSONArray()
        profiles.forEach { p ->
            val descJson = JSONArray()
            p.descriptors.forEach { vec ->
                val vArr = JSONArray()
                vec.forEach { vArr.put(it.toDouble()) }
                descJson.put(vArr)
            }
            arr.put(
                JSONObject().apply {
                    put("employeeId", p.employeeId)
                    put("empCode", p.empCode)
                    put("employeeName", p.employeeName)
                    put("updatedAt", p.updatedAt)
                    put("descriptors", descJson)
                }
            )
        }
        val root = JSONObject().apply {
            put("version", 1)
            put("profiles", arr)
        }
        file.writeText(root.toString(), Charsets.UTF_8)
    }
}
