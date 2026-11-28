package com.huyluong.vnedmontonwidget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

class DualTimeWeatherWidget : AppWidgetProvider() {

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        WeatherSyncWorker.schedule(context)
        syncAndUpdateAll(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_MANUAL_REFRESH) {
            Toast.makeText(context, "Đang cập nhật thời tiết & tỷ giá...", Toast.LENGTH_SHORT).show()
            syncAndUpdateAll(context)
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        WeatherSyncWorker.schedule(context)
        for (id in appWidgetIds) {
            updateWidget(context, appWidgetManager, id, forceFetch = true)
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        updateWidget(context, appWidgetManager, appWidgetId, forceFetch = false)
    }

    companion object {
        const val ACTION_MANUAL_REFRESH = "com.huyluong.vnedmontonwidget.ACTION_MANUAL_REFRESH"
        const val PREFS_NAME = "ios_glass_prefs_v6"
        const val KEY_GLASS_LEVEL = "glass_level"

        private const val KEY_VN_TEMP = "vn_temp"
        private const val KEY_VN_CODE = "vn_code"
        private const val KEY_VN_HUM = "vn_hum"
        private const val KEY_VN_WIND = "vn_wind"
        private const val KEY_VN_FORECAST = "vn_forecast"

        private const val KEY_EDM_TEMP = "edm_temp"
        private const val KEY_EDM_CODE = "edm_code"
        private const val KEY_EDM_HUM = "edm_hum"
        private const val KEY_EDM_WIND = "edm_wind"
        private const val KEY_EDM_FORECAST = "edm_forecast"

        private const val KEY_CAD_VND = "cad_vnd"
        private const val KEY_USD_VND = "usd_vnd"
        private const val KEY_LAST_SYNC = "last_sync_str"

        data class WeatherInfo(
            val temp: Int,
            val code: Int,
            val humidity: Int,
            val wind: Int,
            val forecast5Days: String,
            val isLive: Boolean
        )

        data class FxRates(val cadToVnd: Int, val usdToVnd: Int, val isLive: Boolean)

        fun getGlassLevel(context: Context): Int {
            return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getInt(KEY_GLASS_LEVEL, 1).coerceIn(0, 3)
        }

        fun saveGlassLevel(context: Context, level: Int) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putInt(KEY_GLASS_LEVEL, level.coerceIn(0, 3)).apply()
        }

        fun getCachedWeather(context: Context): Pair<WeatherInfo, WeatherInfo> {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val vn = WeatherInfo(
                temp = prefs.getInt(KEY_VN_TEMP, 31),
                code = prefs.getInt(KEY_VN_CODE, 1),
                humidity = prefs.getInt(KEY_VN_HUM, 68),
                wind = prefs.getInt(KEY_VN_WIND, 9),
                forecast5Days = prefs.getString(KEY_VN_FORECAST, "Đang tải...") ?: "Đang tải...",
                isLive = prefs.contains(KEY_VN_TEMP)
            )
            val edm = WeatherInfo(
                temp = prefs.getInt(KEY_EDM_TEMP, -6),
                code = prefs.getInt(KEY_EDM_CODE, 71),
                humidity = prefs.getInt(KEY_EDM_HUM, 78),
                wind = prefs.getInt(KEY_EDM_WIND, 14),
                forecast5Days = prefs.getString(KEY_EDM_FORECAST, "Đang tải...") ?: "Đang tải...",
                isLive = prefs.contains(KEY_EDM_TEMP)
            )
            return Pair(vn, edm)
        }

        fun getCachedFx(context: Context): FxRates {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return FxRates(
                cadToVnd = prefs.getInt(KEY_CAD_VND, 18250),
                usdToVnd = prefs.getInt(KEY_USD_VND, 25450),
                isLive = prefs.contains(KEY_CAD_VND)
            )
        }

        fun saveCache(context: Context, vn: WeatherInfo, edm: WeatherInfo, fx: FxRates) {
            val nowVn = ZonedDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh"))
                .format(DateTimeFormatter.ofPattern("HH:mm dd/MM"))
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                .putInt(KEY_VN_TEMP, vn.temp)
                .putInt(KEY_VN_CODE, vn.code)
                .putInt(KEY_VN_HUM, vn.humidity)
                .putInt(KEY_VN_WIND, vn.wind)
                .putString(KEY_VN_FORECAST, vn.forecast5Days)
                .putInt(KEY_EDM_TEMP, edm.temp)
                .putInt(KEY_EDM_CODE, edm.code)
                .putInt(KEY_EDM_HUM, edm.humidity)
                .putInt(KEY_EDM_WIND, edm.wind)
                .putString(KEY_EDM_FORECAST, edm.forecast5Days)
                .putInt(KEY_CAD_VND, fx.cadToVnd)
                .putInt(KEY_USD_VND, fx.usdToVnd)
                .putString(KEY_LAST_SYNC, nowVn)
                .apply()
        }

        fun getLastSyncText(context: Context): String {
            return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_LAST_SYNC, "Chưa đồng bộ") ?: "Chưa đồng bộ"
        }

        fun formatVnd(amount: Int): String {
            val symbols = DecimalFormatSymbols(Locale("vi", "VN")).apply {
                groupingSeparator = '.'
            }
            return DecimalFormat("#,###", symbols).format(amount) + "đ"
        }

        fun syncAndUpdateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, DualTimeWeatherWidget::class.java))
            CoroutineScope(Dispatchers.IO).launch {
                val (vnLive, edmLive, fxLive) = fetchAllLive(context)
                for (id in ids) {
                    val options = manager.getAppWidgetOptions(id)
                    val w = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 280)
                    val h = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 140)
                    val views = buildRemoteViews(context, w, h, vnLive, edmLive, fxLive)
                    manager.updateAppWidget(id, views)
                }
            }
        }

        fun updateWidget(context: Context, manager: AppWidgetManager, widgetId: Int, forceFetch: Boolean) {
            val options = manager.getAppWidgetOptions(widgetId)
            val minWidth = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 280)
            val minHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 140)

            val (cachedVn, cachedEdm) = getCachedWeather(context)
            val cachedFx = getCachedFx(context)
            manager.updateAppWidget(widgetId, buildRemoteViews(context, minWidth, minHeight, cachedVn, cachedEdm, cachedFx))

            if (forceFetch) {
                CoroutineScope(Dispatchers.IO).launch {
                    val (vnLive, edmLive, fxLive) = fetchAllLive(context)
                    val views = buildRemoteViews(context, minWidth, minHeight, vnLive, edmLive, fxLive)
                    manager.updateAppWidget(widgetId, views)
                }
            }
        }

        suspend fun fetchAllLive(context: Context): Triple<WeatherInfo, WeatherInfo, FxRates> {
            val (cachedVn, cachedEdm) = getCachedWeather(context)
            val cachedFx = getCachedFx(context)
            val vn = fetchWeather(10.8231, 106.6297, cachedVn)
            val edm = fetchWeather(53.5461, -113.4938, cachedEdm)
            val fx = fetchFxRates(cachedFx)
            if (vn.isLive || edm.isLive || fx.isLive) {
                saveCache(context, vn, edm, fx)
            }
            return Triple(vn, edm, fx)
        }

        fun buildRemoteViews(
            context: Context,
            widthDp: Int,
            heightDp: Int,
            vnWeather: WeatherInfo,
            edmWeather: WeatherInfo,
            fxRates: FxRates
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_dual_clock)
            val glassLvl = getGlassLevel(context)

            val isCompact = widthDp < 240 || heightDp < 120
            val isTall = heightDp >= 185

            val clockSize = when {
                isCompact -> 23f
                isTall -> 36f
                else -> 30f
            }
            val tempSize = when {
                isCompact -> 14f
                isTall -> 20f
                else -> 17f
            }
            val metaSize = if (isCompact) 9f else if (isTall) 11.5f else 10f

            views.setTextViewTextSize(R.id.clock_vn, TypedValue.COMPLEX_UNIT_SP, clockSize)
            views.setTextViewTextSize(R.id.clock_edm, TypedValue.COMPLEX_UNIT_SP, clockSize)
            views.setTextViewTextSize(R.id.tv_vn_temp, TypedValue.COMPLEX_UNIT_SP, tempSize)
            views.setTextViewTextSize(R.id.tv_edm_temp, TypedValue.COMPLEX_UNIT_SP, tempSize)
            views.setTextViewTextSize(R.id.tv_vn_solar, TypedValue.COMPLEX_UNIT_SP, metaSize)
            views.setTextViewTextSize(R.id.tv_edm_solar, TypedValue.COMPLEX_UNIT_SP, metaSize)

            val descVisibility = if (heightDp < 105) View.GONE else View.VISIBLE
            views.setViewVisibility(R.id.tv_vn_weather_desc, descVisibility)
            views.setViewVisibility(R.id.tv_edm_weather_desc, descVisibility)
            views.setViewVisibility(R.id.tv_vn_offset, descVisibility)
            views.setViewVisibility(R.id.tv_edm_offset, descVisibility)

            val shellRes = when (glassLvl) {
                0 -> R.drawable.bg_shell_0
                2 -> R.drawable.bg_shell_2
                3 -> R.drawable.bg_shell_3
                else -> R.drawable.bg_shell_1
            }
            views.setInt(R.id.widget_root, "setBackgroundResource", shellRes)

            val vnNow = ZonedDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh"))
            val edmNow = ZonedDateTime.now(ZoneId.of("America/Edmonton"))
            val diffHours = ChronoUnit.HOURS.between(vnNow.toLocalDateTime(), edmNow.toLocalDateTime())
            val edmDayLabel = when {
                edmNow.toLocalDate().isBefore(vnNow.toLocalDate()) -> "Hôm qua"
                edmNow.toLocalDate().isAfter(vnNow.toLocalDate()) -> "Ngày mai"
                else -> "Hôm nay"
            }

            val vnSevere = isSevereWeather(vnWeather.temp, vnWeather.code, isEdmonton = false)
            val vnLunar = LunarCalendar.convertSolar2Lunar(vnNow.dayOfMonth, vnNow.monthValue, vnNow.year, 7.0)
            views.setTextViewText(R.id.tv_vn_offset, "Hôm nay • +${-diffHours}g")
            views.setTextViewText(R.id.tv_vn_solar, formatSolarDate(vnNow))
            views.setTextViewText(R.id.tv_vn_lunar, vnLunar.formatShort())
            views.setInt(
                R.id.tv_vn_lunar,
                "setBackgroundResource",
                if (vnLunar.isSpecialDay()) R.drawable.bg_lunar_special else R.drawable.bg_lunar_normal
            )
            views.setTextViewText(R.id.tv_vn_temp, "${weatherEmoji(vnWeather.code, vnNow.hour)} ${vnWeather.temp}°")
            val vnDescPrefix = if (vnSevere) "⚠️ Mưa dông • " else "${weatherLabel(vnWeather.code)} • "
            views.setTextViewText(R.id.tv_vn_weather_desc, "${vnDescPrefix}Ẩm ${vnWeather.humidity}%")
            views.setInt(
                R.id.panel_vn,
                "setBackgroundResource",
                pickCardDrawable(context, vnWeather.code, vnNow.hour, vnSevere, glassLvl)
            )

            val edmSevere = isSevereWeather(edmWeather.temp, edmWeather.code, isEdmonton = true)
            val edmLunar = LunarCalendar.convertSolar2Lunar(edmNow.dayOfMonth, edmNow.monthValue, edmNow.year, 7.0)
            views.setTextViewText(R.id.tv_edm_offset, "$edmDayLabel • ${diffHours}g")
            views.setTextViewText(R.id.tv_edm_solar, formatSolarDate(edmNow))
            views.setTextViewText(R.id.tv_edm_lunar, edmLunar.formatShort())
            views.setInt(
                R.id.tv_edm_lunar,
                "setBackgroundResource",
                if (edmLunar.isSpecialDay()) R.drawable.bg_lunar_special else R.drawable.bg_lunar_normal
            )
            views.setTextViewText(R.id.tv_edm_temp, "${weatherEmoji(edmWeather.code, edmNow.hour)} ${edmWeather.temp}°")
            val edmDescPrefix = when {
                edmWeather.temp <= -20 -> "🥶 Rét đậm • "
                edmSevere -> "⚠️ Bão tuyết • "
                else -> "${weatherLabel(edmWeather.code)} • "
            }
            views.setTextViewText(R.id.tv_edm_weather_desc, "${edmDescPrefix}Gió ${edmWeather.wind}km/h")
            views.setInt(
                R.id.panel_edm,
                "setBackgroundResource",
                pickCardDrawable(context, edmWeather.code, edmNow.hour, edmSevere, glassLvl)
            )

            val fxText = "🇨🇦 1 CAD = ${formatVnd(fxRates.cadToVnd)}  •  🇺🇸 1 USD = ${formatVnd(fxRates.usdToVnd)}"
            views.setTextViewText(R.id.tv_fx_rates, fxText)

            val openAppIntent = Intent(context, MainActivity::class.java)
            val openAppPending = PendingIntent.getActivity(
                context, 0, openAppIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.panel_vn, openAppPending)
            views.setOnClickPendingIntent(R.id.panel_edm, openAppPending)

            val refreshIntent = Intent(context, DualTimeWeatherWidget::class.java).apply {
                action = ACTION_MANUAL_REFRESH
            }
            val refreshPending = PendingIntent.getBroadcast(
                context, 1, refreshIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.btn_widget_refresh, refreshPending)

            return views
        }

        fun isSevereWeather(temp: Int, code: Int, isEdmonton: Boolean): Boolean {
            if (code in listOf(75, 86, 95, 96, 99)) return true
            if (isEdmonton && temp <= -20) return true
            return false
        }

        fun pickCardDrawable(context: Context, code: Int, hour: Int, isSevere: Boolean, glassLvl: Int): Int {
            val theme = when {
                isSevere -> "alert"
                code in listOf(71, 73, 75, 77, 85, 86) -> "snow"
                code in listOf(51, 53, 55, 61, 63, 65, 80, 81, 82, 95, 96, 99) -> "rain"
                hour in 17..18 -> "sunset"
                hour >= 19 || hour < 6 -> "night"
                else -> "day"
            }
            val resName = "bg_card_${theme}_${glassLvl}"
            val id = context.resources.getIdentifier(resName, "drawable", context.packageName)
            return if (id != 0) id else R.drawable.bg_card_day_1
        }

        private fun formatSolarDate(zdt: ZonedDateTime): String {
            val dow = when (zdt.dayOfWeek.value) {
                1 -> "Thứ Hai"
                2 -> "Thứ Ba"
                3 -> "Thứ Tư"
                4 -> "Thứ Năm"
                5 -> "Thứ Sáu"
                6 -> "Thứ Bảy"
                else -> "Chủ Nhật"
            }
            return "%s, %02d/%02d/%d".format(dow, zdt.dayOfMonth, zdt.monthValue, zdt.year)
        }

        private fun weatherEmoji(code: Int, hour: Int): String {
            val isNight = hour >= 19 || hour < 6
            return when (code) {
                0 -> if (isNight) "🌙" else "☀️"
                1, 2 -> if (isNight) "☁️" else "⛅"
                3, 45, 48 -> "☁️"
                in 51..67, in 80..82 -> "🌧️"
                in 71..77, 85, 86 -> "❄️"
                in 95..99 -> "⛈️"
                else -> "🌤️"
            }
        }

        private fun weatherLabel(code: Int): String = when (code) {
            0 -> "Trời quang"
            1, 2 -> "Ít mây"
            3 -> "Nhiều mây"
            45, 48 -> "Sương mù"
            in 51..55 -> "Mưa phùn"
            in 61..67, in 80..82 -> "Có mưa"
            in 71..77, 85, 86 -> "Tuyết rơi"
            in 95..99 -> "Dông bão"
            else -> "Ổn định"
        }

        fun fetchWeather(lat: Double, lon: Double, fallback: WeatherInfo): WeatherInfo {
            return try {
                val urlStr = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=temperature_2m,relative_humidity_2m,weather_code,wind_speed_10m&daily=weather_code,temperature_2m_max,temperature_2m_min&forecast_days=5&timezone=auto"
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8000
                    readTimeout = 8000
                    requestMethod = "GET"
                }
                val text = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                val json = JSONObject(text)
                val current = json.getJSONObject("current")
                val daily = json.getJSONObject("daily")
                val times = daily.getJSONArray("time")
                val maxArr = daily.getJSONArray("temperature_2m_max")
                val minArr = daily.getJSONArray("temperature_2m_min")
                val codeArr = daily.getJSONArray("weather_code")

                val sb = StringBuilder()
                for (i in 0 until times.length()) {
                    val dateParts = times.getString(i).split("-")
                    val dLabel = if (dateParts.size == 3) "${dateParts[2]}/${dateParts[1]}" else times.getString(i)
                    val tMin = Math.round(minArr.getDouble(i)).toInt()
                    val tMax = Math.round(maxArr.getDouble(i)).toInt()
                    val emoji = weatherEmoji(codeArr.getInt(i), 12)
                    if (i > 0) sb.append("  |  ")
                    sb.append("$dLabel: $emoji $tMin°..$tMax°")
                }

                WeatherInfo(
                    temp = Math.round(current.getDouble("temperature_2m")).toInt(),
                    code = current.getInt("weather_code"),
                    humidity = current.getInt("relative_humidity_2m"),
                    wind = Math.round(current.getDouble("wind_speed_10m")).toInt(),
                    forecast5Days = sb.toString(),
                    isLive = true
                )
            } catch (_: Exception) {
                fallback.copy(isLive = false)
            }
        }

        fun fetchFxRates(fallback: FxRates): FxRates {
            return try {
                val conn = (URL("https://open.er-api.com/v6/latest/USD").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8000
                    readTimeout = 8000
                    requestMethod = "GET"
                }
                val text = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                val json = JSONObject(text)
                val rates = json.getJSONObject("rates")
                val usdToVnd = rates.getDouble("VND")
                val usdToCad = rates.getDouble("CAD")
                val cadToVnd = usdToVnd / usdToCad
                FxRates(
                    cadToVnd = Math.round(cadToVnd).toInt(),
                    usdToVnd = Math.round(usdToVnd).toInt(),
                    isLive = true
                )
            } catch (_: Exception) {
                fallback.copy(isLive = false)
            }
        }
    }
}
