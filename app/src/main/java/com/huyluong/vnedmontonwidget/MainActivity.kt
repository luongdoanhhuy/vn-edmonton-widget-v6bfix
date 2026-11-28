package com.huyluong.vnedmontonwidget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

class MainActivity : AppCompatActivity() {

    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            setContentView(R.layout.activity_main)
            WeatherSyncWorker.schedule(this)

            val rgGlass = findViewById<RadioGroup>(R.id.rg_glass_level)
            val savedLevel = DualTimeWeatherWidget.getGlassLevel(this)
            when (savedLevel) {
                0 -> rgGlass?.check(R.id.rb_glass_0)
                2 -> rgGlass?.check(R.id.rb_glass_2)
                3 -> rgGlass?.check(R.id.rb_glass_3)
                else -> rgGlass?.check(R.id.rb_glass_1)
            }

            rgGlass?.setOnCheckedChangeListener { _, checkedId ->
                val lvl = when (checkedId) {
                    R.id.rb_glass_0 -> 0
                    R.id.rb_glass_2 -> 2
                    R.id.rb_glass_3 -> 3
                    else -> 1
                }
                DualTimeWeatherWidget.saveGlassLevel(this, lvl)
                refreshPreview(forceNetwork = false)
                DualTimeWeatherWidget.syncAndUpdateAll(this)
            }

            refreshPreview(forceNetwork = true)

            findViewById<Button>(R.id.btn_refresh)?.setOnClickListener {
                refreshPreview(forceNetwork = true)
                DualTimeWeatherWidget.syncAndUpdateAll(this)
                Toast.makeText(this, "Đang đồng bộ thời tiết, dự báo & tỷ giá...", Toast.LENGTH_SHORT).show()
            }

            findViewById<Button>(R.id.btn_pin_widget)?.setOnClickListener {
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        val appWidgetManager = getSystemService(AppWidgetManager::class.java)
                        val myProvider = ComponentName(this, DualTimeWeatherWidget::class.java)
                        if (appWidgetManager != null && appWidgetManager.isRequestPinAppWidgetSupported) {
                            appWidgetManager.requestPinAppWidget(myProvider, null, null)
                            return@setOnClickListener
                        }
                    }
                    Toast.makeText(this, "Nhấn giữ màn hình chính -> Tiện ích -> VN - Edmonton.", Toast.LENGTH_LONG).show()
                } catch (_: Exception) {
                    Toast.makeText(this, "Nhấn giữ màn hình chính -> Tiện ích -> VN - Edmonton.", Toast.LENGTH_LONG).show()
                }
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Lỗi khởi tạo: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    override fun onResume() {
        super.onResume()
        refreshPreview(forceNetwork = true)
        DualTimeWeatherWidget.syncAndUpdateAll(this)
    }

    private fun refreshPreview(forceNetwork: Boolean) {
        val (cachedVn, cachedEdm) = DualTimeWeatherWidget.getCachedWeather(this)
        val cachedFx = DualTimeWeatherWidget.getCachedFx(this)
        renderData(cachedVn, cachedEdm, cachedFx)

        if (!forceNetwork) return

        uiScope.launch {
            try {
                val (vnW, edmW, fx) = withContext(Dispatchers.IO) {
                    DualTimeWeatherWidget.fetchAllLive(this@MainActivity)
                }
                renderData(vnW, edmW, fx)
            } catch (_: Exception) {
            }
        }
    }

    private fun renderData(
        vnW: DualTimeWeatherWidget.Companion.WeatherInfo,
        edmW: DualTimeWeatherWidget.Companion.WeatherInfo,
        fx: DualTimeWeatherWidget.Companion.FxRates
    ) {
        try {
            val glassLvl = DualTimeWeatherWidget.getGlassLevel(this)
            val shellRes = when (glassLvl) {
                0 -> R.drawable.bg_shell_0
                2 -> R.drawable.bg_shell_2
                3 -> R.drawable.bg_shell_3
                else -> R.drawable.bg_shell_1
            }
            findViewById<LinearLayout>(R.id.widget_root)?.setBackgroundResource(shellRes)

            val vnNow = ZonedDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh"))
            val edmNow = ZonedDateTime.now(ZoneId.of("America/Edmonton"))
            val diffHours = ChronoUnit.HOURS.between(vnNow.toLocalDateTime(), edmNow.toLocalDateTime())

            val vnTimeStr = String.format("%02d:%02d", vnNow.hour, vnNow.minute)
            val edmTimeStr = String.format("%02d:%02d", edmNow.hour, edmNow.minute)
            val callStatus = if (vnNow.hour in 7..22 && edmNow.hour in 7..22) {
                "✅ Hiện tại ($vnTimeStr VN / $edmTimeStr EDM) RẤT THUẬN TIỆN để gọi điện!"
            } else {
                "🌙 Hiện tại ($vnTimeStr VN / $edmTimeStr EDM) một bên đang nghỉ ngơi."
            }
            findViewById<TextView>(R.id.tv_call_window_status)?.text = callStatus

            val vnSevere = DualTimeWeatherWidget.isSevereWeather(vnW.temp, vnW.code, false)
            val vnLunar = LunarCalendar.convertSolar2Lunar(vnNow.dayOfMonth, vnNow.monthValue, vnNow.year, 7.0)
            findViewById<TextView>(R.id.tv_vn_offset)?.text = "Hôm nay • +${-diffHours}g"
            findViewById<TextView>(R.id.tv_vn_solar)?.text = "%02d/%02d/%d".format(vnNow.dayOfMonth, vnNow.monthValue, vnNow.year)
            findViewById<TextView>(R.id.tv_vn_lunar)?.apply {
                text = vnLunar.formatShort()
                setBackgroundResource(if (vnLunar.isSpecialDay()) R.drawable.bg_lunar_special else R.drawable.bg_lunar_normal)
            }
            findViewById<TextView>(R.id.tv_vn_temp)?.text = "${vnW.temp}°"
            val vnPrefix = if (vnSevere) "⚠️ Mưa dông • " else ""
            findViewById<TextView>(R.id.tv_vn_weather_desc)?.text = "${vnPrefix}Ẩm ${vnW.humidity}% • Gió ${vnW.wind}km/h"
            findViewById<LinearLayout>(R.id.panel_vn)?.setBackgroundResource(
                DualTimeWeatherWidget.pickCardDrawable(this, vnW.code, vnNow.hour, vnSevere, glassLvl)
            )

            val edmSevere = DualTimeWeatherWidget.isSevereWeather(edmW.temp, edmW.code, true)
            val edmDayLabel = when {
                edmNow.toLocalDate().isBefore(vnNow.toLocalDate()) -> "Hôm qua"
                edmNow.toLocalDate().isAfter(vnNow.toLocalDate()) -> "Ngày mai"
                else -> "Hôm nay"
            }
            val edmLunar = LunarCalendar.convertSolar2Lunar(edmNow.dayOfMonth, edmNow.monthValue, edmNow.year, 7.0)
            findViewById<TextView>(R.id.tv_edm_offset)?.text = "$edmDayLabel • ${diffHours}g"
            findViewById<TextView>(R.id.tv_edm_solar)?.text = "%02d/%02d/%d".format(edmNow.dayOfMonth, edmNow.monthValue, edmNow.year)
            findViewById<TextView>(R.id.tv_edm_lunar)?.apply {
                text = edmLunar.formatShort()
                setBackgroundResource(if (edmLunar.isSpecialDay()) R.drawable.bg_lunar_special else R.drawable.bg_lunar_normal)
            }
            findViewById<TextView>(R.id.tv_edm_temp)?.text = "${edmW.temp}°"
            val edmPrefix = if (edmW.temp <= -20) "🥶 Rét đậm • " else ""
            findViewById<TextView>(R.id.tv_edm_weather_desc)?.text = "${edmPrefix}Ẩm ${edmW.humidity}% • Gió ${edmW.wind}km/h"
            findViewById<LinearLayout>(R.id.panel_edm)?.setBackgroundResource(
                DualTimeWeatherWidget.pickCardDrawable(this, edmW.code, edmNow.hour, edmSevere, glassLvl)
            )

            val cadFormatted = DualTimeWeatherWidget.formatVnd(fx.cadToVnd)
            val usdFormatted = DualTimeWeatherWidget.formatVnd(fx.usdToVnd)
            findViewById<TextView>(R.id.tv_fx_rates)?.text = "🇨🇦 1 CAD = $cadFormatted  •  🇺🇸 1 USD = $usdFormatted"

            val forecastText = "🇻🇳 Việt Nam:
" + vnW.forecast5Days + "

🇨🇦 Edmonton:
" + edmW.forecast5Days
            findViewById<TextView>(R.id.tv_forecast_5days)?.text = forecastText

            val statusSuffix = if (vnW.isLive && edmW.isLive) "Trực tiếp" else "Lưu tạm"
            val lastSync = DualTimeWeatherWidget.getLastSyncText(this)
            findViewById<TextView>(R.id.tv_sync_status)?.text = "Cập nhật: $lastSync ($statusSuffix) • Tự động mỗi 15 phút"
        } catch (_: Exception) {
        }
    }
}
