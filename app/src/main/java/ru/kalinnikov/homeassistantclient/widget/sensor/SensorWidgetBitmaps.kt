package ru.kalinnikov.homeassistantclient.widget.sensor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.content.ContextCompat
import kotlin.math.roundToInt

/**
 * Растровые элементы виджета датчиков.
 *
 * RemoteViews не умеет менять цвет фона с сохранением скруглённых углов, поэтому фон рисуется
 * заранее как скруглённый прямоугольник нужного цвета. Иконки окрашиваются тем же способом,
 * чтобы оставаться видимыми на чёрном и на светлом фоне.
 */
internal object SensorWidgetBitmaps {

    private const val BACKGROUND_WIDTH_PX = 240
    private const val BACKGROUND_HEIGHT_PX = 120
    private const val BACKGROUND_RADIUS_PX = 18f
    private const val ICON_SIZE_DP = 16

    /** Скруглённый фон виджета 2x1 заданного цвета; растягивается на размер виджета. */
    fun roundedBackground(color: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(BACKGROUND_WIDTH_PX, BACKGROUND_HEIGHT_PX, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        Canvas(bitmap).drawRoundRect(
            RectF(0f, 0f, BACKGROUND_WIDTH_PX.toFloat(), BACKGROUND_HEIGHT_PX.toFloat()),
            BACKGROUND_RADIUS_PX,
            BACKGROUND_RADIUS_PX,
            paint,
        )
        return bitmap
    }

    /** Векторная иконка заданного цвета в размере 16 dp. */
    fun icon(context: Context, drawableId: Int, color: Int): Bitmap {
        val size = (ICON_SIZE_DP * context.resources.displayMetrics.density).roundToInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val drawable = requireNotNull(ContextCompat.getDrawable(context, drawableId)).mutate()
        drawable.setBounds(0, 0, size, size)
        drawable.setTint(color)
        drawable.draw(Canvas(bitmap))
        return bitmap
    }

    /** Тёмный фон: по яркости (формула Rec. 601), альфа не учитывается. */
    fun isDark(color: Int): Boolean {
        val red = (color shr 16) and 0xFF
        val green = (color shr 8) and 0xFF
        val blue = color and 0xFF
        return 0.299 * red + 0.587 * green + 0.114 * blue < 128.0
    }

    /** Основной цвет текста и иконок, контрастный фону. */
    fun primaryTextColor(background: Int): Int = if (isDark(background)) 0xFFEAF2FA.toInt() else 0xFF1B2430.toInt()

    /** Второстепенный цвет текста (время обновления), контрастный фону. */
    fun secondaryTextColor(background: Int): Int = if (isDark(background)) 0xFFAFBBC7.toInt() else 0xFF5A6675.toInt()
}
