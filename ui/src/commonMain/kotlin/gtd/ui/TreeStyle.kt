// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.ui

import androidx.compose.ui.graphics.Color

/** How the tree of the areas tells its things apart. Each device has its own. */
enum class TreeStyle { ONE, EARTH, STRENGTH, BAR }

internal fun nameOf(style: TreeStyle) = when (style) {
    TreeStyle.ONE -> t("Un solo color", "One colour")
    TreeStyle.EARTH -> t("Tonos tierra", "Earth tones")
    TreeStyle.STRENGTH -> t("De más a menos fuerza", "From strong to soft")
    TreeStyle.BAR -> t("Barra a la izquierda", "Bar at the left")
}

/** The colour of a drawing, and the one behind it. */
internal class Tint(val front: Color, val back: Color = Color.Transparent)

private fun tint(front: Long, back: Long) = Tint(Color(front), Color(back))

private val grey = tint(0xFF8A7770, 0xFFEEE6E1) to tint(0xFFB9A8A1, 0xFF2F2723)
private val one = tint(0xFFA84A32, 0xFFF9E6DE) to tint(0xFFF2B09A, 0xFF47291F)
private val earth = mapOf(
    Kind.AREA to (tint(0xFFA84A32, 0xFFF3D3C7) to tint(0xFFF2B09A, 0xFF52291C)),
    Kind.GOAL to (tint(0xFF7B2D3B, 0xFFEBD3D5) to tint(0xFFE79AA8, 0xFF4A232B)),
    Kind.PROJECT to (tint(0xFFB87028, 0xFFF6E3CC) to tint(0xFFE8B36C, 0xFF46331C)),
    Kind.ROUTINE to (tint(0xFF8C7355, 0xFFEAE1D3) to tint(0xFFC8B592, 0xFF393226)),
)
private val strength = mapOf(
    Kind.AREA to (tint(0xFFFFFFFF, 0xFFA84A32) to tint(0xFF4E1C0D, 0xFFF2B09A)),
    Kind.GOAL to (tint(0xFFA84A32, 0xFFF3CDBF) to tint(0xFFFBDDD2, 0xFF7A3A26)),
    Kind.PROJECT to (tint(0xFFA84A32, 0xFFFAEBE4) to tint(0xFFF2B09A, 0xFF3F261E)),
    Kind.ROUTINE to (tint(0xFF8A7770, 0xFFF4EEEA) to tint(0xFFB9A8A1, 0xFF2C2421)),
)
private val faintBar = tint(0xFFE3D9D4, 0xFFE3D9D4) to tint(0xFF4A3E39, 0xFF4A3E39)

/** They are written beside terracotta, and follow the colour that the person gives to the app. */
internal fun tintOf(style: TreeStyle?, kind: Kind?, isDark: Boolean, accent: Accent): Tint {
    val both = when {
        kind == null -> grey
        kind == Kind.ACTION -> if (style == TreeStyle.BAR) faintBar else grey
        style == TreeStyle.ONE -> one
        style == TreeStyle.STRENGTH -> strength.getValue(kind)
        else -> earth.getValue(kind)
    }
    val chosen = if (isDark) both.second else both.first
    return Tint(chosen.front.besideOf(accent), chosen.back.besideOf(accent))
}
