package com.tms.ahforever.design

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.tms.ahforever.R

fun hex(rgb: Long, opacity: Float = 1f): Color = Color(0xFF000000 or rgb).copy(alpha = opacity)

/** Row E palette and type, the same as the iPhone app's (`ios/AHForever/Design/Theme.swift`). */
object Theme {
    val ink = hex(0x120F0B)
    /** The warm dark brown that dims rows passing under the status bar and tab bar, over the parchment map. */
    val shade = hex(0x24160A)
    /** Lettering that sits straight on the parchment map, outside any panel. */
    val onParchment = hex(0x3A2410)
    val text = hex(0xF4EAD6)
    val muted = hex(0xE9DCC0, 0.8f)
    val gold = hex(0xF0CF7A)
    val goldTrim = hex(0xE6C065)
    val goldDeep = hex(0xB0883A)
    val hairline = hex(0xE6C065, 0.35f)
    val rowDivider = hex(0xE6C065, 0.15f)
    val burgundy = hex(0x8C1D1D)
    val burgundyDark = hex(0x5A1212)
    val cream = hex(0xFFE7B0)
    val parchment = hex(0xDCC596)
    val good = hex(0x6CFF5A)
    /** A loss, where [good] is a gain. */
    val bad = hex(0xFF6B5A)
    val marketBlue = hex(0x7FC8FF)
    /** The warm brown of a panel. Android has no Liquid Glass, so panels are this colour, slightly see-through. */
    val panelTop = hex(0x5A3A1A, 0.93f)
    val panelBottom = hex(0x472C13, 0.95f)

    /** Border colour for an item's quality, as documented in `docs/DATA.md`. */
    fun qualityBorder(quality: Int): Color = when (quality) {
        0 -> hex(0x9D9D9D)
        2 -> hex(0x1EFF00)
        3 -> hex(0x0070DD)
        4 -> hex(0xA335EE)
        5 -> hex(0xFF8000)
        else -> Color.White
    }

    /** Name colour. Rare and epic are lifted so they stay readable on dark panels. */
    fun qualityName(quality: Int): Color = when (quality) {
        2 -> good
        3 -> hex(0x5AA8FF)
        4 -> hex(0xC58BFF)
        else -> qualityBorder(quality)
    }

    private fun cinzelFont(weight: FontWeight) =
        Font(R.font.cinzel, weight = weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))

    private val cinzelFamily = FontFamily(
        cinzelFont(FontWeight.SemiBold), cinzelFont(FontWeight.Bold), cinzelFont(FontWeight.ExtraBold), cinzelFont(FontWeight.Black),
    )

    fun cinzel(size: Int, weight: FontWeight = FontWeight.Bold, color: Color = gold, tracking: TextUnit = 0.sp) =
        TextStyle(fontFamily = cinzelFamily, fontSize = size.sp, fontWeight = weight, color = color, letterSpacing = tracking)
}

/** The iPhone's text sizes, so both apps set type the same way. */
object Type {
    private fun style(size: Int, weight: FontWeight = FontWeight.Normal, color: Color = Theme.text) =
        TextStyle(fontSize = size.sp, fontWeight = weight, color = color, lineHeight = (size * 1.28f).sp)

    fun title2(weight: FontWeight = FontWeight.Normal, color: Color = Theme.text) = style(22, weight, color)
    fun title3(weight: FontWeight = FontWeight.Normal, color: Color = Theme.text) = style(20, weight, color)
    fun headline(color: Color = Theme.text) = style(17, FontWeight.SemiBold, color)
    fun body(weight: FontWeight = FontWeight.Normal, color: Color = Theme.text) = style(17, weight, color)
    fun subheadline(weight: FontWeight = FontWeight.Normal, color: Color = Theme.text) = style(15, weight, color)
    fun footnote(weight: FontWeight = FontWeight.Normal, color: Color = Theme.text) = style(13, weight, color)
    fun caption(weight: FontWeight = FontWeight.Normal, color: Color = Theme.muted) = style(12, weight, color)
    fun caption2(weight: FontWeight = FontWeight.Normal, color: Color = Theme.muted) = style(11, weight, color)
}
