package com.xexqq.diary

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

@Immutable
class AppIconDef(val id: String, val name: String, val bg: Color, val alias: String, val fg: Int)

/** Готовые иконки приложения. Каждая соответствует activity-alias в манифесте. */
val APP_ICONS: List<AppIconDef> = listOf(
    AppIconDef("classic", "Классика", Color(0xFF2F5BEA), "IconClassic", R.drawable.ic_fg),
    AppIconDef("sunset", "Закат", Color(0xFFE5484D), "IconSunset", R.drawable.ic_fg_sunset),
    AppIconDef("forest", "Лес", Color(0xFF2D6A4A), "IconForest", R.drawable.ic_fg_forest),
    AppIconDef("violet", "Сирень", Color(0xFF6D3FD0), "IconViolet", R.drawable.ic_fg_violet),
    AppIconDef("night", "Ночь", Color(0xFF15132E), "IconNight", R.drawable.ic_fg_night),
    AppIconDef("graphite", "Графит", Color(0xFF1A1A1C), "IconGraphite", R.drawable.ic_fg_graphite),
    AppIconDef("amber", "Янтарь", Color(0xFFB45309), "IconAmber", R.drawable.ic_fg_amber),
)

/**
 * Смена иконки включением одного alias и выключением остальных. Свою картинку Android поставить иконкой приложения не даёт,
 * поэтому набор фиксированный. Некоторые лаунчеры при смене могут перезапустить приложение или обновить значок с задержкой.
 */
object AppIcons {
    private const val NS = "com.xexqq.diary."
    private const val DEFAULT_ID = "classic"

    private fun comp(ctx: Context, def: AppIconDef) = ComponentName(ctx.packageName, NS + def.alias)

    fun current(ctx: Context): String {
        val pm = ctx.packageManager
        for (d in APP_ICONS) {
            val st = try {
                pm.getComponentEnabledSetting(comp(ctx, d))
            } catch (e: Exception) {
                PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
            }
            val on = st == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
                (st == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && d.id == DEFAULT_ID)
            if (on) return d.id
        }
        return DEFAULT_ID
    }

    /** Сначала включаем нужный alias, потом выключаем остальные: на экране всегда есть хотя бы один значок. */
    fun set(ctx: Context, id: String): Boolean {
        val target = APP_ICONS.firstOrNull { it.id == id } ?: return false
        return try {
            val pm = ctx.packageManager
            pm.setComponentEnabledSetting(comp(ctx, target), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
            for (d in APP_ICONS) if (d.id != id) {
                pm.setComponentEnabledSetting(comp(ctx, d), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
            }
            true
        } catch (e: Exception) {
            false
        }
    }
}
