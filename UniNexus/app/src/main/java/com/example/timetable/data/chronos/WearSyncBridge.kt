package com.example.timetable.data.chronos

import android.content.Context
import android.net.Uri
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import org.json.JSONArray
import org.json.JSONObject

/**
 * Bidirectional Bluetooth Wearable Data Layer bridge between Android phone (:app)
 * and Xiaomi Watch 2 Pro (:wear, no-SIM companion mode).
 */
object WearSyncBridge {
    const val PATH_STATE_SYNC = "/chronos/v2/state"
    const val PATH_LUNCH_SYNC = "/chronos/v2/lunch_today"
    const val PATH_OPEN_COMMUTE_HOME = "/chronos/v2/open_commute_home"
    const val PATH_QUICK_ENTRY = "/chronos/v2/quick_entry"
    const val PATH_LUNCH_RATING = "/chronos/v2/lunch_rating"
    const val PATH_PACKING_TOGGLE = "/chronos/v2/packing_toggle"

    const val KEY_PAYLOAD_JSON = "payload_json"
    const val KEY_UPDATED_AT = "updated_at"

    /** Push complete current snapshot to Xiaomi Watch 2 Pro over Bluetooth DataClient. */
    fun pushStateToWatch(context: Context, payloadJson: String) {
        runCatching {
            val req = PutDataMapRequest.create(PATH_STATE_SYNC).apply {
                dataMap.putString(KEY_PAYLOAD_JSON, payloadJson)
                dataMap.putLong(KEY_UPDATED_AT, System.currentTimeMillis())
            }.asPutDataRequest().setUrgent()
            Wearable.getDataClient(context).putDataItem(req)
        }
    }

    /** Push today's real lunch menu (vendor, main dish, side dishes, date) to Xiaomi Watch 2 Pro. */
    fun pushTodayLunchToWatch(
        context: Context,
        dateIso: String,
        vendor: String,
        mainDish: String,
        sideDishes: List<String>
    ) {
        val sidesText = sideDishes.filter { it.isNotBlank() }.joinToString("、")
        val preview = buildString {
            if (mainDish.isNotBlank()) append(mainDish)
            if (sidesText.isNotBlank()) {
                if (isNotEmpty()) append("｜")
                append(sidesText)
            }
        }
        val payload = JSONObject().apply {
            put("lunchDate", dateIso)
            put("lunchVendor", vendor.trim())
            put("lunchMain", mainDish.trim())
            put("lunchSides", sidesText)
            put("lunchPreview", preview)
            put("updatedAt", System.currentTimeMillis())
        }.toString()

        // Cache locally so future state syncs preserve the real lunch menu
        runCatching {
            context.getSharedPreferences("chronos_watch_lunch_cache", Context.MODE_PRIVATE)
                .edit()
                .putString("lunch_date", dateIso)
                .putString("lunch_vendor", vendor.trim())
                .putString("lunch_main", mainDish.trim())
                .putString("lunch_sides", sidesText)
                .putString("lunch_preview", preview)
                .apply()
        }

        // Push dedicated lunch item AND trigger urgent delivery
        runCatching {
            val req = PutDataMapRequest.create(PATH_LUNCH_SYNC).apply {
                dataMap.putString(KEY_PAYLOAD_JSON, payload)
                dataMap.putLong(KEY_UPDATED_AT, System.currentTimeMillis())
            }.asPutDataRequest().setUrgent()
            Wearable.getDataClient(context).putDataItem(req)
        }
    }

    /** Read cached real lunch menu JSON (synced from LunchScreen) for Cloud / Web 2.0 upload. */
    fun readCachedTodayLunchJson(context: Context): String = runCatching {
        val prefs = context.getSharedPreferences("chronos_watch_lunch_cache", Context.MODE_PRIVATE)
        val date = prefs.getString("lunch_date", "").orEmpty().trim()
        val main = prefs.getString("lunch_main", "").orEmpty().trim()
        val preview = prefs.getString("lunch_preview", "").orEmpty().trim()
        if (date.isBlank() || (main.isBlank() && preview.isBlank())) return@runCatching ""
        JSONObject().apply {
            put("date", date)
            put("vendor", prefs.getString("lunch_vendor", "").orEmpty().trim())
            put("mainDish", main)
            put("sides", prefs.getString("lunch_sides", "").orEmpty().trim())
            put("preview", preview)
        }.toString()
    }.getOrDefault("")

    /** Build compact JSON payload tailored for Wear OS round screen & period state machine. */
    fun buildWatchPayloadJson(
        includePeriod8: Boolean,
        shuanglianTempC: Double?,
        shuanglianPop: Int?,
        beishiTempC: Double?,
        beishiPop: Int?,
        lunchDate: String = "",
        lunchVendor: String = "",
        lunchMain: String = "",
        lunchSides: String = "",
        lunchPreview: String = "",
        lunchRating: Int = 0,
        officialLeaveReminder: String = "",
        packingLabels: List<Pair<String, Boolean>> = emptyList(),
        upcomingSummary: String = ""
    ): String {
        return JSONObject().apply {
            put("includePeriod8", includePeriod8)
            put("morningBusTime", "07:03")
            put("shuanglianTempC", shuanglianTempC ?: JSONObject.NULL)
            put("shuanglianPop", shuanglianPop ?: JSONObject.NULL)
            put("beishiTempC", beishiTempC ?: JSONObject.NULL)
            put("beishiPop", beishiPop ?: JSONObject.NULL)
            put("lunchDate", lunchDate)
            put("lunchVendor", lunchVendor)
            put("lunchMain", lunchMain)
            put("lunchSides", lunchSides)
            put("lunchPreview", lunchPreview)
            put("lunchRating", lunchRating)
            put("officialLeaveReminder", officialLeaveReminder)
            put("upcomingSummary", upcomingSummary)
            put("packingItems", JSONArray().apply {
                packingLabels.forEach { (label, checked) ->
                    put(JSONObject().apply {
                        put("label", label)
                        put("checked", checked)
                    })
                }
            })
            put("updatedAt", System.currentTimeMillis())
        }.toString()
    }

    data class QuickEntryPayload(
        val type: String, // "homework" | "exam"
        val subject: String,
        val content: String,
        val period: Int?,
        val timestamp: Long
    )

    /** Pure-Kotlin parser for quick-entry payloads sent from Xiaomi Watch 2 Pro. */
    fun parseQuickEntry(rawJson: String, fallbackNow: Long = System.currentTimeMillis()): QuickEntryPayload? {
        val obj = runCatching { JSONObject(rawJson) }.getOrNull() ?: return null
        val type = obj.optString("type", obj.optString("kind", "homework"))
            .trim()
            .lowercase()
            .let { if (it == "exam") "exam" else "homework" }
        val subject = obj.optString("subject", "其他").trim().ifBlank { "其他" }
        val content = obj.optString("content", obj.optString("title", "")).trim()
        if (content.isBlank()) return null
        val period = if (obj.has("period") && !obj.isNull("period")) {
            obj.optInt("period", -1).takeIf { it in 0..8 }
        } else null
        val ts = obj.optLong("timestamp", fallbackNow).takeIf { it > 0L } ?: fallbackNow
        return QuickEntryPayload(type = type, subject = subject, content = content, period = period, timestamp = ts)
    }

    interface IncomingWatchCallback {
        fun onOpenCommuteHome()
        fun onQuickEntry(entry: QuickEntryPayload)
        fun onLunchRating(stars: Int)
        fun onPackingToggle(label: String, checked: Boolean)
    }

    fun createMessageListener(callback: IncomingWatchCallback): MessageClient.OnMessageReceivedListener {
        return MessageClient.OnMessageReceivedListener { event: MessageEvent ->
            val raw = runCatching { String(event.data, Charsets.UTF_8) }.getOrDefault("")
            when (event.path) {
                PATH_OPEN_COMMUTE_HOME -> callback.onOpenCommuteHome()
                PATH_QUICK_ENTRY -> {
                    parseQuickEntry(raw)?.let { callback.onQuickEntry(it) }
                }
                PATH_LUNCH_RATING -> {
                    val stars = raw.trim().toIntOrNull()
                        ?: runCatching { JSONObject(raw).optInt("stars", 0) }.getOrDefault(0)
                    if (stars in 1..5) callback.onLunchRating(stars)
                }
                PATH_PACKING_TOGGLE -> {
                    val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return@OnMessageReceivedListener
                    callback.onPackingToggle(
                        label = obj.optString("label", ""),
                        checked = obj.optBoolean("checked", false)
                    )
                }
            }
        }
    }

    fun createDataListener(callback: IncomingWatchCallback): DataClient.OnDataChangedListener {
        return DataClient.OnDataChangedListener { events: DataEventBuffer ->
            for (event in events) {
                if (event.type != DataEvent.TYPE_CHANGED) continue
                val uri: Uri = event.dataItem.uri
                if (uri.path == PATH_LUNCH_RATING) {
                    val stars = DataMapItem.fromDataItem(event.dataItem).dataMap.getInt("stars", 0)
                    if (stars in 1..5) callback.onLunchRating(stars)
                }
            }
        }
    }
}
