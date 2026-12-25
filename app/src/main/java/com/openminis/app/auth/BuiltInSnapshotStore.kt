package com.openminis.app.auth

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 「免费模型」列表页用的轻量快照：详情页每次成功同步后写一份，
 * 列表页不必再打一轮网络就能显示 剩余额度 / 模型数 / 今日签到。
 */
object BuiltInSnapshotStore {
    private const val PREFS = "builtin_snapshots"

    data class Snapshot(
        val platform: String,
        val modelCount: Int,
        val remaining: String?,
        val total: String?,
        val claimedToday: Boolean?,
        val canClaim: Boolean?,
        val streak: Int,
        val pointsToday: Int,
        val checkinMessage: String?,
        val at: Long,
    )

    fun save(
        context: Context,
        platform: String,
        modelCount: Int,
        quotaRows: List<Pair<String, String>>,
        checkin: BuiltInCheckin?,
    ) {
        val obj = JSONObject()
        obj.put("model_count", modelCount)
        val rows = JSONArray()
        for ((k, v) in quotaRows) rows.put(JSONArray().put(k).put(v))
        obj.put("quota", rows)
        if (checkin != null && checkin.error == null) {
            obj.put("checkin_ok", true)
            obj.put("claimed", checkin.claimedToday)
            obj.put("can_claim", checkin.canClaim)
            obj.put("streak", checkin.streak)
            obj.put("points_today", checkin.pointsToday)
            checkin.message?.let { obj.put("checkin_msg", it) }
        }
        obj.put("at", System.currentTimeMillis())
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString("snap_$platform", obj.toString())
            .apply()
    }

    fun load(context: Context, platform: String): Snapshot? {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("snap_$platform", null) ?: return null
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        var remaining: String? = null
        var total: String? = null
        val rows = obj.optJSONArray("quota")
        if (rows != null) {
            for (i in 0 until rows.length()) {
                val pair = rows.optJSONArray(i) ?: continue
                when (pair.optString(0)) {
                    "剩余额度" -> remaining = pair.optString(1).takeIf { it.isNotBlank() }
                    "总额度" -> total = pair.optString(1).takeIf { it.isNotBlank() }
                }
            }
        }
        val hasCheckin = obj.optBoolean("checkin_ok", false)
        return Snapshot(
            platform = platform,
            modelCount = obj.optInt("model_count", 0),
            remaining = remaining,
            total = total,
            claimedToday = if (hasCheckin) obj.optBoolean("claimed", false) else null,
            canClaim = if (hasCheckin) obj.optBoolean("can_claim", false) else null,
            streak = if (hasCheckin) obj.optInt("streak", 0) else 0,
            pointsToday = if (hasCheckin) obj.optInt("points_today", 0) else 0,
            checkinMessage = obj.optString("checkin_msg", "").takeIf { it.isNotBlank() },
            at = obj.optLong("at", 0L),
        )
    }

    fun clear(context: Context, platform: String) {
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .remove("snap_$platform")
            .apply()
    }
}