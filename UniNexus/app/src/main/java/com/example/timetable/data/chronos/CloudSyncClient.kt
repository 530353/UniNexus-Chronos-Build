package com.example.timetable.data.chronos

import com.example.timetable.data.AppDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class LocationWeatherSnapshot(
    val id: String,
    val name: String,
    val label: String,
    val temperatureC: Double?,
    val tempMinC: Double?,
    val tempMaxC: Double?,
    val weatherText: String,
    val precipitationProbPercent: Int,
    val source: String
) {
    val shouldBringUmbrella: Boolean get() = precipitationProbPercent >= 40
}

data class DualWeatherSnapshot(
    val shuanglian: LocationWeatherSnapshot,
    val beishi: LocationWeatherSnapshot,
    val source: String,
    val fetchedAt: Long
) {
    val maxPrecipitationProb: Int get() = maxOf(shuanglian.precipitationProbPercent, beishi.precipitationProbPercent)
    val shouldBringUmbrella: Boolean get() = maxPrecipitationProb >= 40
}

data class WeatherSnapshot(
    val precipitationProbPercent: Int,
    val tempMinC: Double?,
    val tempMaxC: Double?,
    val source: String,
    val fetchedAt: Long
) {
    val shouldBringUmbrella: Boolean get() = precipitationProbPercent >= 40
}

data class BusArrivalSnapshot(
    val routeName: String,
    val stopName: String,
    val etaMinutes: Int?,
    val statusText: String
)

data class HomeCommutePlan(
    val type: String, // "direct" | "transfer"
    val routeSummary: String,
    val boardingStop: String,
    val destination: String,
    val walkMinutes: Int,
    val waitEtaMinutes: Int?,
    val rideMinutes: Int,
    val transferMinutes: Int,
    val totalMinutes: Int?,
    val statusText: String
)

data class HomeCommuteStop(
    val id: String,
    val name: String,
    val walkMinutes: Int,
    val supportedRoutes: List<String>,
    val transferHint: String,
    val plans: List<HomeCommutePlan>
)

data class HomeCommuteResponse(
    val destination: String,
    val configured: Boolean,
    val tdxStatus: String, // "ok" | "unconfigured" | "auth_failed" | "api_error" | "no_service"
    val httpStatus: Int?,
    val message: String,
    val stops: List<HomeCommuteStop>,
    val recommendedPlans: List<HomeCommutePlan>
)

data class SyncResult(
    val ok: Boolean,
    val message: String,
    val pushedCount: Int = 0,
    val pulledCount: Int = 0,
    val remoteIncludePeriod8: Boolean? = null
)

object CloudSyncClient {
    const val DEFAULT_WORKER_URL = "https://uninexus-chronos-api.1060175a.workers.dev"
    const val DEFAULT_BUS_ROUTES = "L217,5035,5032,5039,L218"
    private const val CACHE_TTL_MS = 30 * 60_000L

    private const val OPEN_METEO_SHUANGLIAN =
        "https://api.open-meteo.com/v1/forecast?latitude=24.956&longitude=121.196&current=temperature_2m,weather_code&daily=precipitation_probability_max,temperature_2m_max,temperature_2m_min&timezone=Asia%2FTaipei&forecast_days=1"
    private const val OPEN_METEO_BEISHI =
        "https://api.open-meteo.com/v1/forecast?latitude=24.945&longitude=121.218&current=temperature_2m,weather_code&daily=precipitation_probability_max,temperature_2m_max,temperature_2m_min&timezone=Asia%2FTaipei&forecast_days=1"

    @Volatile
    private var cachedWeather: WeatherSnapshot? = null
    @Volatile
    private var cachedDualWeather: DualWeatherSnapshot? = null

    private fun wmoToZh(code: Int?): String = when (code) {
        0 -> "晴朗"
        1 -> "大致晴朗"
        2 -> "局部多雲"
        3 -> "陰天"
        45, 48 -> "有霧"
        in 51..57 -> "毛毛雨"
        in 61..65 -> "下雨"
        in 66..67 -> "凍雨"
        in 71..77 -> "降雪"
        in 80..82 -> "陣雨"
        in 95..99 -> "雷陣雨"
        else -> "多雲"
    }

    private fun parseOpenMeteo(raw: String, id: String, name: String, label: String): LocationWeatherSnapshot {
        val root = JSONObject(raw)
        val current = root.optJSONObject("current")
        val daily = root.getJSONObject("daily")
        val temp = current?.optDouble("temperature_2m", Double.NaN)?.takeIf { !it.isNaN() }
        val wCode = if (current != null && current.has("weather_code") && !current.isNull("weather_code")) current.optInt("weather_code") else null
        val pop = daily.getJSONArray("precipitation_probability_max").optInt(0, 0)
        val tmax = daily.optJSONArray("temperature_2m_max")?.optDouble(0, Double.NaN)?.takeIf { !it.isNaN() }
        val tmin = daily.optJSONArray("temperature_2m_min")?.optDouble(0, Double.NaN)?.takeIf { !it.isNaN() }
        return LocationWeatherSnapshot(
            id = id,
            name = name,
            label = label,
            temperatureC = temp,
            tempMinC = tmin,
            tempMaxC = tmax,
            weatherText = wmoToZh(wCode),
            precipitationProbPercent = pop,
            source = "open-meteo"
        )
    }

    private fun parseLocationObj(obj: JSONObject, fallbackSource: String): LocationWeatherSnapshot {
        return LocationWeatherSnapshot(
            id = obj.optString("id", "beishi"),
            name = obj.optString("name", "平鎮北勢里"),
            label = obj.optString("label", "平鎮高中"),
            temperatureC = obj.optDouble("temperatureC", Double.NaN).takeIf { !it.isNaN() },
            tempMinC = obj.optDouble("tempMinC", Double.NaN).takeIf { !it.isNaN() },
            tempMaxC = obj.optDouble("tempMaxC", Double.NaN).takeIf { !it.isNaN() },
            weatherText = obj.optString("weatherText", "多雲時晴"),
            precipitationProbPercent = obj.optInt("precipitationProbPercent", 0),
            source = obj.optString("source", fallbackSource)
        )
    }

    suspend fun fetchDualWeather(workerUrl: String, now: Long = System.currentTimeMillis()): DualWeatherSnapshot? =
        withContext(Dispatchers.IO) {
            cachedDualWeather?.let {
                if (now - it.fetchedAt < CACHE_TTL_MS) return@withContext it
            }

            val cleanWorker = workerUrl.trim().trimEnd('/')
            if (cleanWorker.isNotEmpty()) {
                val remote = runCatching {
                    val raw = httpGet("$cleanWorker/api/weather")
                    val obj = JSONObject(raw)
                    val locs = obj.optJSONObject("locations") ?: return@runCatching null
                    val s = locs.optJSONObject("shuanglian") ?: return@runCatching null
                    val b = locs.optJSONObject("beishi") ?: return@runCatching null
                    val src = obj.optString("source", "cloudflare")
                    DualWeatherSnapshot(
                        shuanglian = parseLocationObj(s, src),
                        beishi = parseLocationObj(b, src),
                        source = src,
                        fetchedAt = now
                    )
                }.getOrNull()
                if (remote != null) {
                    cachedDualWeather = remote
                    return@withContext remote
                }
            }

            val fallback = runCatching {
                val sRaw = httpGet(OPEN_METEO_SHUANGLIAN)
                val bRaw = httpGet(OPEN_METEO_BEISHI)
                DualWeatherSnapshot(
                    shuanglian = parseOpenMeteo(sRaw, "shuanglian", "平鎮雙連里", "住家"),
                    beishi = parseOpenMeteo(bRaw, "beishi", "平鎮北勢里", "平鎮高中"),
                    source = "open-meteo",
                    fetchedAt = now
                )
            }.getOrNull()
            if (fallback != null) cachedDualWeather = fallback
            fallback
        }

    suspend fun fetchWeather(workerUrl: String, now: Long = System.currentTimeMillis()): WeatherSnapshot? =
        withContext(Dispatchers.IO) {
            cachedWeather?.let {
                if (now - it.fetchedAt < CACHE_TTL_MS) return@withContext it
            }
            val dual = fetchDualWeather(workerUrl, now) ?: return@withContext null
            val snap = WeatherSnapshot(
                precipitationProbPercent = dual.maxPrecipitationProb,
                tempMinC = dual.beishi.tempMinC,
                tempMaxC = dual.beishi.tempMaxC,
                source = dual.source,
                fetchedAt = now
            )
            cachedWeather = snap
            snap
        }

    suspend fun fetchBusArrivals(workerUrl: String, routeKeyword: String): List<BusArrivalSnapshot> =
        withContext(Dispatchers.IO) {
            val cleanWorker = workerUrl.trim().trimEnd('/')
            val cleanRoute = routeKeyword.trim()
            if (cleanWorker.isEmpty() || cleanRoute.isEmpty()) return@withContext emptyList()
            runCatching {
                val encoded = URLEncoder.encode(cleanRoute, "UTF-8")
                val raw = httpGet("$cleanWorker/api/bus?routes=$encoded")
                val obj = JSONObject(raw)
                val arr = obj.optJSONArray("arrivals") ?: JSONArray()
                (0 until arr.length()).map { i ->
                    val item = arr.getJSONObject(i)
                    BusArrivalSnapshot(
                        routeName = item.optString("routeName", cleanRoute),
                        stopName = item.optString("stopName", ""),
                        etaMinutes = if (item.has("etaMinutes") && !item.isNull("etaMinutes")) item.optInt("etaMinutes") else null,
                        statusText = item.optString("statusText", "查詢中")
                    )
                }
            }.getOrDefault(emptyList())
        }

    suspend fun fetchHomeCommute(workerUrl: String, routes: String = DEFAULT_BUS_ROUTES): HomeCommuteResponse =
        withContext(Dispatchers.IO) {
            val cleanWorker = workerUrl.trim().trimEnd('/')
            if (cleanWorker.isEmpty()) {
                return@withContext HomeCommuteResponse(
                    destination = "營房前",
                    configured = false,
                    tdxStatus = "unconfigured",
                    httpStatus = null,
                    message = "請先於設定頁填寫 Cloudflare Worker URL",
                    stops = defaultStaticStops(),
                    recommendedPlans = emptyList()
                )
            }
            runCatching {
                val encoded = URLEncoder.encode(routes.ifBlank { DEFAULT_BUS_ROUTES }, "UTF-8")
                val raw = httpGet("$cleanWorker/api/commute/home?routes=$encoded&city=Taoyuan")
                val obj = JSONObject(raw)
                val stopsArr = obj.optJSONArray("stops") ?: JSONArray()
                val stops = (0 until stopsArr.length()).map { i ->
                    val s = stopsArr.getJSONObject(i)
                    val sup = s.optJSONArray("supportedRoutes") ?: JSONArray()
                    val plansArr = s.optJSONArray("plans") ?: JSONArray()
                    HomeCommuteStop(
                        id = s.optString("id", ""),
                        name = s.optString("name", ""),
                        walkMinutes = s.optInt("walkMinutes", 0),
                        supportedRoutes = (0 until sup.length()).map { sup.optString(it) },
                        transferHint = s.optString("transferHint", ""),
                        plans = (0 until plansArr.length()).map { parsePlan(plansArr.getJSONObject(it)) }
                    )
                }
                val recArr = obj.optJSONArray("recommendedPlans") ?: JSONArray()
                HomeCommuteResponse(
                    destination = obj.optString("destination", "營房前"),
                    configured = obj.optBoolean("configured", false),
                    tdxStatus = obj.optString("tdxStatus", "unconfigured"),
                    httpStatus = if (obj.has("httpStatus") && !obj.isNull("httpStatus")) obj.optInt("httpStatus") else null,
                    message = obj.optString("message", ""),
                    stops = if (stops.isNotEmpty()) stops else defaultStaticStops(),
                    recommendedPlans = (0 until recArr.length()).map { parsePlan(recArr.getJSONObject(it)) }
                )
            }.getOrElse {
                HomeCommuteResponse(
                    destination = "營房前",
                    configured = true,
                    tdxStatus = "api_error",
                    httpStatus = null,
                    message = "查詢失敗：${it.message ?: "網路錯誤"}",
                    stops = defaultStaticStops(),
                    recommendedPlans = emptyList()
                )
            }
        }

    private fun parsePlan(p: JSONObject): HomeCommutePlan = HomeCommutePlan(
        type = p.optString("type", "direct"),
        routeSummary = p.optString("routeSummary", ""),
        boardingStop = p.optString("boardingStop", ""),
        destination = p.optString("destination", "營房前"),
        walkMinutes = p.optInt("walkMinutes", 0),
        waitEtaMinutes = if (p.has("waitEtaMinutes") && !p.isNull("waitEtaMinutes")) p.optInt("waitEtaMinutes") else null,
        rideMinutes = p.optInt("rideMinutes", 0),
        transferMinutes = p.optInt("transferMinutes", 0),
        totalMinutes = if (p.has("totalMinutes") && !p.isNull("totalMinutes")) p.optInt("totalMinutes") else null,
        statusText = p.optString("statusText", "")
    )

    private fun defaultStaticStops(): List<HomeCommuteStop> = listOf(
        HomeCommuteStop("pjhs", "平鎮高中站牌", 2, listOf("L217", "L218", "5035", "5032", "5039"), "校門口最近站牌", emptyList()),
        HomeCommuteStop("library", "平鎮圖書分館站牌", 5, listOf("L217", "5035", "5032", "5039"), "沿環南路步行約 5 分鐘", emptyList()),
        HomeCommuteStop("cht", "中華電信站牌", 7, listOf("5035", "5032", "5039", "L218"), "幹線交會站牌", emptyList()),
        HomeCommuteStop("pharma", "第一製藥廠站牌", 9, listOf("L217", "L218", "5035", "5032", "5039"), "路線交會最密備案站牌", emptyList())
    )

    /** Push local Chronos v2 data then pull remote updates (UUIDv7 + updated_at LWW). */
    suspend fun syncNow(
        db: AppDatabase,
        workerUrl: String,
        syncToken: String,
        lastSyncAt: Long,
        includePeriod8: Boolean = false,
        busRoutes: String = DEFAULT_BUS_ROUTES,
        todayLunchMenuJson: String = ""
    ): SyncResult = withContext(Dispatchers.IO) {
        val cleanWorker = workerUrl.trim().trimEnd('/')
        if (cleanWorker.isEmpty()) {
            return@withContext SyncResult(false, "請先設定 Cloudflare Worker URL")
        }
        val headers = mutableMapOf("Content-Type" to "application/json")
        if (syncToken.isNotBlank()) {
            headers["Authorization"] = "Bearer ${syncToken.trim()}"
        }

        runCatching {
            val now = System.currentTimeMillis()
            val zone = ChronosJson.TAIPEI_ZONE
            val todayIso = java.time.LocalDate.now(zone).toString()
            val tomorrowIso = java.time.LocalDate.now(zone).plusDays(1).toString()
            val fmtDate: (Long) -> String = { ms ->
                java.time.Instant.ofEpochMilli(ms).atZone(zone).toLocalDate().toString()
            }

            val localBlocks = db.timeBlockDao().getAllActive()
            val localOverrides = db.periodOverrideDao().getAllActive()
            val localRatings = db.lunchRatingDao().getAllActive()
            val localAttendance = db.attendanceRecordDao().getAllActive()
            val localSubjects = db.subjectDao().getAll()
            val subjectMap = localSubjects.associateBy { it.id }
            val localTimetable = db.timetableDao().getAll()
            val localHomeworks = db.homeworkDao().getAllWithDue()
            val localExams = db.examDao().getAll()
            val examMap = localExams.associateBy { it.id }
            val localGrades = db.gradeDao().getAll()
            val localPacking = db.packingItemDao().getByDate(todayIso) + db.packingItemDao().getByDate(tomorrowIso)

            val pushBody = JSONObject().apply {
                put("since", lastSyncAt)
                put("updated_at", now)
                put("includePeriod8", includePeriod8)
                put("subjects", JSONArray().apply {
                    localSubjects.forEach { s ->
                        put(JSONObject().apply {
                            put("id", s.remoteUuid ?: "sub_${s.id}")
                            put("name", s.name)
                            put("credits", s.credits ?: JSONObject.NULL)
                            put("category", s.category.name)
                            put("teacher", s.teacher ?: "")
                            put("color", s.color)
                            put("classroom", s.classroom ?: "")
                            put("updated_at", s.updatedAt.takeIf { it > 0L } ?: now)
                        })
                    }
                })
                put("timetable_entries", JSONArray().apply {
                    localTimetable.forEach { t ->
                        val sub = subjectMap[t.subjectId]
                        put(JSONObject().apply {
                            put("id", "tt_${t.dayOfWeek}_${t.period}")
                            put("dayOfWeek", t.dayOfWeek)
                            put("period", t.period)
                            put("subjectId", sub?.remoteUuid ?: "sub_${t.subjectId}")
                            put("subjectName", sub?.name ?: "")
                            put("teacher", sub?.teacher ?: "")
                            put("classroom", sub?.classroom ?: "")
                            put("isTutoring", t.isTutoring)
                            put("isCalendarDriven", t.isCalendarDriven)
                            put("updated_at", now)
                        })
                    }
                })
                put("homeworks", JSONArray().apply {
                    localHomeworks.forEach { h ->
                        val sub = subjectMap[h.subjectId]
                        put(JSONObject().apply {
                            put("id", h.remoteUuid ?: "hw_${h.id}")
                            put("title", h.title)
                            put("subjectName", sub?.name ?: "")
                            put("type", h.type.name)
                            put("estimatedMinutes", h.estimatedMinutes ?: JSONObject.NULL)
                            put("dueDate", fmtDate(h.dueAt))
                            put("dueAt", h.dueAt)
                            put("isDone", h.isDone)
                            put("updated_at", h.updatedAt.takeIf { it > 0L } ?: h.createdAt)
                        })
                    }
                })
                put("exams", JSONArray().apply {
                    localExams.forEach { e ->
                        val sub = subjectMap[e.subjectId]
                        put(JSONObject().apply {
                            put("id", e.remoteUuid ?: "exam_${e.id}")
                            put("title", e.title)
                            put("subjectName", sub?.name ?: "")
                            put("type", e.type.name)
                            put("scope", e.scope ?: "")
                            put("date", fmtDate(e.examAt))
                            put("examAt", e.examAt)
                            put("score", e.score ?: JSONObject.NULL)
                            put("fullScore", e.fullScore ?: 100)
                            put("isDone", e.isDone)
                            put("updated_at", e.updatedAt.takeIf { it > 0L } ?: e.createdAt)
                        })
                    }
                })
                put("grades", JSONArray().apply {
                    localGrades.forEach { g ->
                        val ex = examMap[g.examId]
                        val sub = ex?.let { subjectMap[it.subjectId] }
                        put(JSONObject().apply {
                            put("id", g.remoteUuid ?: "grade_${g.id}")
                            put("examId", ex?.remoteUuid ?: "exam_${g.examId}")
                            put("examName", ex?.title ?: "")
                            put("subjectName", sub?.name ?: "")
                            put("score", g.score)
                            put("fullScore", g.fullScore)
                            put("rank", g.rank ?: JSONObject.NULL)
                            put("classAvg", g.classAvg ?: JSONObject.NULL)
                            put("note", g.note ?: "")
                            put("updated_at", g.updatedAt.takeIf { it > 0L } ?: g.createdAt)
                        })
                    }
                })
                put("packing_items", JSONArray().apply {
                    localPacking.forEach { p ->
                        put(JSONObject().apply {
                            put("id", p.id)
                            put("date", p.date)
                            put("itemKey", p.itemKey)
                            put("label", p.label)
                            put("category", p.category)
                            put("reason", p.reason)
                            put("isChecked", p.isChecked)
                            put("updated_at", p.updatedAt.takeIf { it > 0L } ?: p.createdAt)
                        })
                    }
                })
                put("time_blocks", JSONArray().apply {
                    localBlocks.forEach { put(ChronosJson.timeBlockToJson(it)) }
                })
                put("period_overrides", JSONArray().apply {
                    localOverrides.forEach { o ->
                        put(JSONObject().apply {
                            put("id", o.id)
                            put("date", o.date)
                            put("period", o.period)
                            put("override_type", o.overrideType)
                            put("leave_subtype", o.leaveSubtype ?: JSONObject.NULL)
                            put("title", o.title)
                            put("location", o.location ?: JSONObject.NULL)
                            put("release_to_free_slot", o.releaseToFreeSlot)
                            put("group_id", o.groupId ?: JSONObject.NULL)
                            put("sync_version", o.syncVersion)
                            put("updated_at", o.updatedAt)
                            put("deleted_at", o.deletedAt ?: JSONObject.NULL)
                        })
                    }
                })
                put("lunch_ratings", JSONArray().apply {
                    localRatings.forEach { r ->
                        put(JSONObject().apply {
                            put("id", r.id)
                            put("date", r.date)
                            put("stars", r.stars)
                            put("note", r.note)
                            put("updated_at", r.updatedAt)
                        })
                    }
                })
                put("attendance_records", JSONArray().apply {
                    localAttendance.forEach { a ->
                        put(JSONObject().apply {
                            put("id", a.id)
                            put("date", a.date)
                            put("periods", a.periods)
                            put("type", a.leaveType)
                            put("is_official_leave", a.isOfficialLeave)
                            put("note", a.reason)
                            put("updated_at", a.updatedAt)
                        })
                    }
                })
                put("user_preferences", JSONArray().apply {
                    put(JSONObject().apply {
                        put("id", "includePeriod8")
                        put("key", "includePeriod8")
                        put("value", includePeriod8)
                        put("updated_at", now)
                    })
                    put(JSONObject().apply {
                        put("id", "busRoutes")
                        put("key", "busRoutes")
                        put("value", busRoutes)
                        put("updated_at", now)
                    })
                    if (todayLunchMenuJson.isNotBlank()) {
                        runCatching { JSONObject(todayLunchMenuJson) }.getOrNull()?.let { menuObj ->
                            put(JSONObject().apply {
                                put("id", "todayLunchMenu")
                                put("key", "todayLunchMenu")
                                put("value", menuObj)
                                put("updated_at", now)
                            })
                        }
                    }
                })
            }
            httpPost("$cleanWorker/api/sync/push", pushBody.toString(), headers)

            val pullRaw = httpGet("$cleanWorker/api/sync/pull?since=$lastSyncAt", headers)
            val pullObj = JSONObject(pullRaw)
            var pulled = 0

            val remoteBlocks = pullObj.optJSONArray("time_blocks")
            if (remoteBlocks != null) {
                for (i in 0 until remoteBlocks.length()) {
                    val rb = ChronosJson.timeBlockFromJson(remoteBlocks.getJSONObject(i))
                    val existing = db.timeBlockDao().getById(rb.id)
                    if (existing == null || rb.updatedAt >= existing.updatedAt) {
                        db.timeBlockDao().upsert(rb)
                        pulled++
                    }
                }
            }
            val remoteRatings = pullObj.optJSONArray("lunch_ratings")
            if (remoteRatings != null) {
                for (i in 0 until remoteRatings.length()) {
                    val r = remoteRatings.getJSONObject(i)
                    val date = r.optString("date", "")
                    if (date.isBlank()) continue
                    val updatedAt = r.optLong("updated_at", 0L)
                    val existing = db.lunchRatingDao().getByDate(date)
                    if (existing == null || updatedAt >= existing.updatedAt) {
                        db.lunchRatingDao().upsert(
                            LunchRating(
                                id = r.optString("id", existing?.id ?: UuidV7.generate()),
                                date = date,
                                stars = r.optInt("stars", 3).coerceIn(1, 5),
                                note = r.optString("note", ""),
                                updatedAt = updatedAt
                            )
                        )
                        pulled++
                    }
                }
            }
            val remoteP8 = if (pullObj.has("includePeriod8")) pullObj.optBoolean("includePeriod8") else null

            val totalPushed = localBlocks.size + localOverrides.size + localRatings.size +
                localAttendance.size + localSubjects.size + localTimetable.size +
                localHomeworks.size + localExams.size + localGrades.size + localPacking.size
            SyncResult(
                ok = true,
                message = "同步完成（上傳 $totalPushed 筆、合併 $pulled 筆）",
                pushedCount = totalPushed,
                pulledCount = pulled,
                remoteIncludePeriod8 = remoteP8
            )
        }.getOrElse {
            SyncResult(false, "同步失敗（可能離線或伺服器未就緒）：${it.message ?: "網路錯誤"}")
        }
    }

    data class AiAgentActionResult(
        val op: String,
        val summary: String,
        val ok: Boolean
    )

    data class AiAgentResponse(
        val reply: String,
        val executedActions: List<AiAgentActionResult>,
        val apiUsed: String
    )

    private fun extractAiTextFromResponseJson(raw: String): String {
        val json = JSONObject(raw)
        val direct = json.optString("output_text", "").trim()
        if (direct.isNotEmpty()) return direct

        val outputArr = json.optJSONArray("output")
        if (outputArr != null) {
            val sb = StringBuilder()
            for (i in 0 until outputArr.length()) {
                val item = outputArr.optJSONObject(i) ?: continue
                val t = item.optString("text", "")
                if (t.isNotBlank()) sb.appendLine(t)
                val contentArr = item.optJSONArray("content") ?: continue
                for (j in 0 until contentArr.length()) {
                    val c = contentArr.optJSONObject(j) ?: continue
                    val ct = c.optString("text", c.optString("output_text", ""))
                    if (ct.isNotBlank()) sb.appendLine(ct)
                }
            }
            val joined = sb.toString().trim()
            if (joined.isNotEmpty()) return joined
        }

        return json.getJSONArray("choices")
            .getJSONObject(0)
            .getJSONObject("message")
            .getString("content")
            .trim()
    }

    suspend fun askByokAi(
        config: ByokAiConfig,
        prompt: String,
        systemPrompt: String = "你是 UniNexus Chronos 高中學習與時間規劃助理。請以繁體中文提供簡潔、可執行的建議。"
    ): Result<String> = withContext(Dispatchers.IO) {
        if (!config.isConfigured) {
            return@withContext Result.failure(IllegalStateException("尚未設定 BYOK API Key"))
        }
        runCatching {
            val base = config.baseUrl.trim().trimEnd('/')
            val headers = mapOf(
                "Content-Type" to "application/json",
                "Authorization" to "Bearer ${config.apiKey.trim()}"
            )

            fun callResponses(): String {
                val endpoint = when {
                    base.endsWith("/responses") -> base
                    base.endsWith("/chat/completions") -> base.removeSuffix("/chat/completions") + "/responses"
                    else -> "$base/responses"
                }
                val body = JSONObject().apply {
                    put("model", config.model.trim())
                    put("instructions", systemPrompt)
                    put("input", prompt)
                    put("max_output_tokens", 2048)
                }
                return extractAiTextFromResponseJson(httpPost(endpoint, body.toString(), headers, readTimeoutMs = 45000))
            }

            fun callChat(): String {
                val endpoint = when {
                    base.endsWith("/chat/completions") -> base
                    base.endsWith("/responses") -> base.removeSuffix("/responses") + "/chat/completions"
                    else -> "$base/chat/completions"
                }
                val body = JSONObject().apply {
                    put("model", config.model.trim())
                    put("messages", JSONArray().apply {
                        put(JSONObject().apply {
                            put("role", "system")
                            put("content", systemPrompt)
                        })
                        put(JSONObject().apply {
                            put("role", "user")
                            put("content", prompt)
                        })
                    })
                    put("temperature", 0.3)
                }
                return extractAiTextFromResponseJson(httpPost(endpoint, body.toString(), headers, readTimeoutMs = 45000))
            }

            if (base.endsWith("/chat/completions")) {
                callChat()
            } else {
                try {
                    callResponses()
                } catch (e: Exception) {
                    val msg = e.message.orEmpty()
                    if (msg.contains("HTTP 400") || msg.contains("HTTP 404") || msg.contains("HTTP 405") || msg.contains("HTTP 501")) {
                        callChat()
                    } else {
                        throw e
                    }
                }
            }
        }
    }

    /**
     * Full-Control AI System Agent via Cloudflare Worker (/api/ai/agent).
     * Executes 100% of system read/write operations across all 12 synced tables + live TDX bus.
     */
    suspend fun invokeFullControlAiAgent(
        workerUrl: String,
        syncToken: String,
        config: ByokAiConfig,
        message: String,
        fullControl: Boolean = true
    ): Result<AiAgentResponse> = withContext(Dispatchers.IO) {
        if (workerUrl.isBlank() || syncToken.isBlank()) {
            return@withContext Result.failure(IllegalStateException("請先於設定頁填寫 Worker 網址與 SYNC_TOKEN"))
        }
        if (!config.isConfigured) {
            return@withContext Result.failure(IllegalStateException("尚未設定 BYOK API Key、Base URL 或 Model"))
        }
        runCatching {
            val base = workerUrl.trim().trimEnd('/')
            val body = JSONObject().apply {
                put("message", message.trim())
                put("fullControl", fullControl)
                put("aiConfig", JSONObject().apply {
                    put("apiKey", config.apiKey.trim())
                    put("baseUrl", config.baseUrl.trim())
                    put("model", config.model.trim())
                    put("apiMode", "auto")
                })
            }
            val raw = httpPost(
                "$base/api/ai/agent",
                body.toString(),
                mapOf(
                    "Content-Type" to "application/json",
                    "Authorization" to "Bearer ${syncToken.trim()}"
                ),
                readTimeoutMs = 60000
            )
            val json = JSONObject(raw)
            if (!json.optBoolean("ok", true)) {
                error(json.optString("message", "AI 總控執行失敗"))
            }
            val actionsArr = json.optJSONArray("executedActions")
            val actions = mutableListOf<AiAgentActionResult>()
            if (actionsArr != null) {
                for (i in 0 until actionsArr.length()) {
                    val obj = actionsArr.optJSONObject(i) ?: continue
                    actions.add(
                        AiAgentActionResult(
                            op = obj.optString("op", ""),
                            summary = obj.optString("summary", obj.optString("op", "")),
                            ok = obj.optBoolean("ok", false)
                        )
                    )
                }
            }
            AiAgentResponse(
                reply = json.optString("reply", "已完成操作。"),
                executedActions = actions,
                apiUsed = json.optString("apiUsed", "responses")
            )
        }
    }

    private fun httpGet(urlStr: String, headers: Map<String, String> = emptyMap()): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8000
            readTimeout = 8000
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code !in 200..299) error("HTTP $code")
            text
        } finally {
            conn.disconnect()
        }
    }

    private fun httpPost(
        urlStr: String,
        jsonBody: String,
        headers: Map<String, String> = emptyMap(),
        readTimeoutMs: Int = 15000
    ): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 10000
            readTimeout = readTimeoutMs
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        return try {
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(jsonBody) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code !in 200..299) error("HTTP $code: ${text.take(180)}")
            text
        } finally {
            conn.disconnect()
        }
    }
}
