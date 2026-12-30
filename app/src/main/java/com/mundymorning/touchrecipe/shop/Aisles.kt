package com.mundymorning.touchrecipe.shop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import com.mundymorning.touchrecipe.ui.art.painted
import com.mundymorning.touchrecipe.ui.art.paperNow

/**
 * The picture on an aisle's round sign, on a grid of 48: [fill] and [line] are paper-white, [cut] is scratched out of the white again.
 * The five aisles the owner painted are redrawn after the painting; the others follow their manner.
 */
internal enum class Sign(val fill: String, val line: String = "", val cut: String = "", val pen: Float = 1.6f, val knife: Float = 1.1f) {
    LEAF("M24.3 24.8C20.2 22 20.6 15.4 28.6 11.4C30.6 17.6 28.8 22.8 24.3 24.8Z M23.2 32.4C16.4 32.8 13.2 28.6 12.8 21.4C19 22 22.8 25.6 23.2 32.4Z", "M23.5 37C23.6 33 23.8 28.6 24.3 24.4 M24.2 32.4C24.4 26.8 28.4 22.8 35.4 22.2C34.8 28.8 31 32.6 24.2 32.4Z M24.6 32C26.8 29.6 29 27.7 31.4 26", "M24.6 23.4C24.8 20.4 25.7 17.6 27.1 15.2 M22.4 31.2C20.4 28.2 18.2 26 15.9 24.4", pen = 1.5f, knife = 1.1f),
    FISH("M14.4 25.2C19 26.1 24.4 26.3 29.6 25.8C29.7 27.2 30.1 28.5 30.8 29.6C29.7 30 28.6 30.2 27.4 30.2C22.4 30.2 17.8 28.8 14.4 25.2Z M31.8 20C34.8 21.1 37.2 22.8 39 25C36.8 27.5 34.4 29.2 31.8 30C30.2 27 30.2 23 31.8 20Z M14.8 25L8 18.8C9.4 22.4 9.6 23.8 9.6 25C9.6 26.4 9.4 27.8 8 31.2Z M21 18.8L20.4 14.8C23.4 15.2 25.8 16.4 27.6 18.6Z M26.4 30C25.8 32.2 24.4 33.6 21.8 34.4C22.4 33 22.2 31.4 21.6 29.6Z", "M14.4 25C17.6 20.6 22.2 18.6 27.4 18.8C32.4 19 36.2 21.6 39 25C36 28.6 32 30.4 27.4 30.4C22.4 30.4 17.8 29 14.4 25Z", "M34.45 23.6a0.55 0.55 0 1 0 1.1 0a0.55 0.55 0 1 0 -1.1 0ZM29 21.8C27.9 23.6 27.8 25.2 28.2 27", pen = 1.5f, knife = 1.1f),
    CHEESE("M11.8 22.6C15.6 18.6 21 15 27.2 13C31 14 34.8 15.9 37.6 18.4L11.8 22.6Z M11.8 24.8L38.2 20.4V31.6L11.8 36.2V32.6C13.4 32.4 14.2 31.6 14.2 30.6C14.2 29.6 13.4 29 11.8 29.2Z", "", "M21.9 18.2a1.5 1 0 1 0 3 0a1.5 1 0 1 0 -3 0ZM15.9 27.6a1.5 1.5 0 1 0 3 0a1.5 1.5 0 1 0 -3 0ZM23.6 26.6a1.4 1.4 0 1 0 2.8 0a1.4 1.4 0 1 0 -2.8 0ZM18.9 32a1.5 1.5 0 1 0 3 0a1.5 1.5 0 1 0 -3 0ZM27.8 30.6a1.6 1.6 0 1 0 3.2 0a1.6 1.6 0 1 0 -3.2 0ZM32.6 25.4a1.4 1.4 0 1 0 2.8 0a1.4 1.4 0 1 0 -2.8 0Z", pen = 0.6f, knife = 1.0f),
    JAR("", "M17.4 12.6H30.8C31.5 12.6 31.8 13 31.8 13.6V15.2C31.8 15.8 31.5 16.2 30.8 16.2H17.4C16.7 16.2 16.4 15.8 16.4 15.2V13.6C16.4 13 16.7 12.6 17.4 12.6Z M18.4 18.4C16.4 19.2 15.4 20.6 15.4 22.6V33C15.4 35.2 16.4 36.2 18.6 36.2H29.6C31.8 36.2 32.8 35.2 32.8 33V22.6C32.8 20.6 31.8 19.2 29.8 18.4 M18.6 23.2H29.6V32.8H18.6Z", pen = 1.7f),
    LOAF("M10.6 33.4C8.8 30.6 10.6 26 15.4 23.2C20.2 20.4 27.6 17.4 32.8 17.4C37.2 17.4 40.2 20.8 39.4 24.8C38.6 28.4 34.8 29.6 30.2 30.8C24.6 32.2 19.6 34.2 16 34.6C13.6 34.9 11.6 34.9 10.6 33.4Z", "", "M16.4 22.4C18.8 22.8 20.4 24.4 20.8 27 M22.6 19.8C24.9 20.2 26.3 21.7 26.7 24.2 M28.8 17.8C30.9 18.3 32.1 19.8 32.4 22.4", pen = 0.6f, knife = 1.6f),
    SANDWICH("M12 23.2C12 18 17 15.2 24 15.2C31 15.2 36 18 36 23.2Z M12.4 29.8H35.6V31.4C35.6 33.4 34.4 34.6 32.6 34.6H15.4C13.6 34.6 12.4 33.4 12.4 31.4ZM22.3 10.6a1.7 1.7 0 1 0 3.4 0a1.7 1.7 0 1 0 -3.4 0Z", "M24 12V15.4 M11 26.5C12.8 25.1 14.6 25.1 16.4 26.5C18 27.7 19.4 27.7 21 26.5C22.8 25.1 24.8 25.1 26.6 26.5C28.2 27.7 29.8 27.7 31.4 26.5C33.2 25.1 35.2 25.1 37 26.5", "M18.4 19.6L19.6 18.8 M23 18L24.4 17.8 M28 19L29.4 19.6", pen = 1.7f, knife = 1.1f),
    FLAKE("", "M24.0 24.0L24.0 11.4 M20.9 13.9L24.0 17.0L27.1 13.9 M24.0 24.0L34.9 17.7 M31.2 16.3L30.1 20.5L34.3 21.6 M24.0 24.0L34.9 30.3 M34.3 26.4L30.1 27.5L31.2 31.7 M24.0 24.0L24.0 36.6 M27.1 34.1L24.0 31.0L20.9 34.1 M24.0 24.0L13.1 30.3 M16.8 31.7L17.9 27.5L13.7 26.4 M24.0 24.0L13.1 17.7 M13.7 21.6L17.9 20.5L16.8 16.3", pen = 1.7f),
    COOKIE("M24 12C17.2 12 11.8 17.4 11.8 24.2C11.8 31 17.2 36.4 24 36.4C30.8 36.4 36.2 31 36.2 24.2C34 24.8 31.8 23.8 31.2 21.8C28.4 22.4 26.2 20.4 26.6 17.6C24.6 17 23.6 14.6 24 12Z", "", "M16.7 19.8a1.5 1.5 0 1 0 3 0a1.5 1.5 0 1 0 -3 0ZM18 28a1.8 1.8 0 1 0 3.6 0a1.8 1.8 0 1 0 -3.6 0ZM25.9 30.6a1.5 1.5 0 1 0 3 0a1.5 1.5 0 1 0 -3 0ZM24.2 24.2a1.4 1.4 0 1 0 2.8 0a1.4 1.4 0 1 0 -2.8 0ZM14.7 25a0.9 0.9 0 1 0 1.8 0a0.9 0.9 0 1 0 -1.8 0ZM30.2 26.8a1.2 1.2 0 1 0 2.4 0a1.2 1.2 0 1 0 -2.4 0ZM23.3 34a0.7 0.7 0 1 0 1.4 0a0.7 0.7 0 1 0 -1.4 0Z", pen = 0.6f, knife = 0.4f),
    GLASS("M17 23.6C19.2 22.2 21.6 24.8 24.2 23.6C26.6 22.5 28.8 24.6 31 23.4L30 33.6C29.9 34.3 29.6 34.6 29 34.6H19C18.4 34.6 18.1 34.3 18 33.6Z", "M15.6 18.6H32.4L30.8 34.2C30.7 35.4 30 36.2 28.8 36.2H19.2C18 36.2 17.3 35.4 17.2 34.2Z M25.2 18.4L27.4 11.6L31.4 10.4", pen = 1.6f),
    SPRAY("M18.6 25.4C18.6 22.8 21 22.4 21.4 19.8H27.4C27.8 22.4 30.4 23 30.4 26V34C30.4 35.6 29.6 36.4 28 36.4H21C19.4 36.4 18.6 35.6 18.6 34Z M20.6 11.8H29C31 11.8 32.2 13 32.2 15.2H27.2V18.2H21.6V15.4H18.6V12.6ZM12.9 11.6a0.9 0.9 0 1 0 1.8 0a0.9 0.9 0 1 0 -1.8 0ZM11.7 14a0.9 0.9 0 1 0 1.8 0a0.9 0.9 0 1 0 -1.8 0ZM12.9 16.4a0.9 0.9 0 1 0 1.8 0a0.9 0.9 0 1 0 -1.8 0Z", "M20.6 15.6C20.2 17.6 18.8 18.8 16.8 19.2", "M21.6 27.2H27.4V32.6H21.6Z", pen = 1.5f, knife = 1.1f),
    SOAP("M12.2 28C12.2 24.8 14.4 23 17.8 23H30.2C33.6 23 35.8 24.8 35.8 28C35.8 32.2 32.8 35 28.8 35H19.2C15.2 35 12.2 32.2 12.2 28Z", "M17.3 17.6a2.7 2.7 0 1 0 5.4 0a2.7 2.7 0 1 0 -5.4 0ZM23.7 14.4a3.5 3.5 0 1 0 7 0a3.5 3.5 0 1 0 -7 0ZM30.4 19.6a1.6 1.6 0 1 0 3.2 0a1.6 1.6 0 1 0 -3.2 0Z", "M18.4 26.8H29.6", pen = 1.5f, knife = 1.6f),
    PAW("M24 23.8C28 23.8 32.2 28.2 32.2 32C32.2 34.6 30.2 35.8 28 35.4C26.4 35.1 25.2 34.6 24 34.6C22.8 34.6 21.6 35.1 20 35.4C17.8 35.8 15.8 34.6 15.8 32C15.8 28.2 20 23.8 24 23.8ZM12 23.6a2.4 3.2 0 1 0 4.8 0a2.4 3.2 0 1 0 -4.8 0ZM17.4 16.8a2.6 3.6 0 1 0 5.2 0a2.6 3.6 0 1 0 -5.2 0ZM25.4 16.8a2.6 3.6 0 1 0 5.2 0a2.6 3.6 0 1 0 -5.2 0ZM31.2 23.6a2.4 3.2 0 1 0 4.8 0a2.4 3.2 0 1 0 -4.8 0Z", pen = 0.6f),
    BASKET("M12 22.6H36L33.4 33.8C33.1 35.2 32.2 36 30.8 36H17.2C15.8 36 14.9 35.2 14.6 33.8Z", "M16.4 22.4C16.4 15.6 19.2 12 24 12C28.8 12 31.6 15.6 31.6 22.4", "M18.4 26.4L18.9 32.4 M22.2 26.4L22.4 32.4 M25.8 26.4L25.6 32.4 M29.6 26.4L29.1 32.4", pen = 1.8f, knife = 1.3f),
    HOUSE("M15 25L24 17L33 25V35.2H15Z", "M10.8 24.4L24 12.6L37.2 24.4 M31 13.6V18.4", "M21.2 35.4V29.4C21.2 27.6 22.4 26.4 24 26.4C25.6 26.4 26.8 27.6 26.8 29.4V35.4", pen = 1.9f, knife = 1.3f),
    CART("M15.4 18.4H36.4L33 28.6H18.2ZM18.6 33.6a2 2 0 1 0 4 0a2 2 0 1 0 -4 0ZM28.6 33.6a2 2 0 1 0 4 0a2 2 0 1 0 -4 0Z", "M10.4 13.8H14L18.2 28.6H33", "M20.6 20.4L21.6 26.6 M25.6 20.4V26.6 M30.8 20.4L29.6 26.6", pen = 1.8f, knife = 1.2f),
    SIGN("M13.4 16.4H31.4L36.6 21.4L31.4 26.4H13.4Z", "M22.6 11.6V16.4 M22.6 26.4V36.6 M18.6 36.6H26.6", "M17.4 21.4H29", pen = 1.9f, knife = 1.4f),
    SHOP("M13.4 13H34.6L37 20.6C37 22.4 35.8 23.4 34.2 23.4C32.6 23.4 31.6 22.4 31.4 21C31.2 22.4 30 23.4 28.6 23.4C27 23.4 26 22.4 25.8 21C25.6 22.4 24.4 23.4 23 23.4C21.6 23.4 20.4 22.4 20.2 21C20 22.4 18.8 23.4 17.2 23.4C15.6 23.4 11 22.8 11 20.6Z", "M14.6 25V35.6H33.4V25 M26.4 35.4V28H30.6V35.4 M17.6 28H23.4V32H17.6Z", "M18.8 13.2L17.4 20 M24 13.2V20 M29.2 13.2L30.4 20", pen = 1.7f, knife = 1.2f),
    ;

    /** Read once and kept: a long list shows the same few signs again and again. */
    val paths by lazy(LazyThreadSafetyMode.PUBLICATION) { listOf(fill, line, cut).map { d -> if (d.isEmpty()) null else PathParser().parsePathString(d).toPath().apply { fillType = PathFillType.NonZero } } }
}

/** How one aisle of the shopping list looks. [art] is the name of a decoration in assets/art/pieces. */
@Immutable
internal data class AisleLook(val title: String, val sign: Sign, val light: Color, val dark: Color, val motto: Pair<String, String>?, val art: String)

internal object Aisles {
    const val AT_HOME = "Have at home"

    private val known = mapOf(
        "Produce" to AisleLook("Produce", Sign.LEAF, Color(0xFF1F4D3A), Color(0xFF3B7A5D), "Fresh flavors" to "for a brighter table", "aisle_produce"),
        "Bakery" to AisleLook("Bakery", Sign.LOAF, Color(0xFFAE3A29), Color(0xFFC9584A), "Fresh breads" to "and sweet treats", "aisle_bakery"),
        "Deli" to AisleLook("Deli", Sign.SANDWICH, Color(0xFF64631F), Color(0xFF8E8C3E), "Sliced thin" to "and ready to share", "day_olive"),
        "Meat & seafood" to AisleLook("Meat & Seafood", Sign.FISH, Color(0xFF8E1B10), Color(0xFFB64A3E), "Quality ingredients" to "for delicious meals", "aisle_meat"),
        "Dairy" to AisleLook("Dairy & Eggs", Sign.CHEESE, Color(0xFFA07209), Color(0xFFC39A35), "Creamy essentials" to "for everyday cooking", "aisle_dairy"),
        "Frozen" to AisleLook("Frozen", Sign.FLAKE, Color(0xFF2F5F7A), Color(0xFF5A8CA8), "Kept cold" to "for busy evenings", "day_sage"),
        "Pantry" to AisleLook("Pantry", Sign.JAR, Color(0xFF1F4D3A), Color(0xFF3B7A5D), "Staples to keep" to "good food going", "aisle_pantry"),
        "Snacks" to AisleLook("Snacks", Sign.COOKIE, Color(0xFFA5511B), Color(0xFFC97C47), "A little something" to "between meals", "leaf"),
        "Beverages" to AisleLook("Beverages", Sign.GLASS, Color(0xFF7A2E4B), Color(0xFFA95C7A), "Something to drink" to "with every plate", "lemon_corner"),
        "Household" to AisleLook("Household", Sign.SPRAY, Color(0xFF4B5A66), Color(0xFF7B8C99), "What keeps" to "the kitchen shining", "sprig"),
        "Personal care" to AisleLook("Personal Care", Sign.SOAP, Color(0xFF5E4C7E), Color(0xFF8C7AAE), "The small things" to "everyone needs", "day_rosemary"),
        "Baby & pet" to AisleLook("Baby & Pet", Sign.PAW, Color(0xFF256462), Color(0xFF4F9490), "For the littlest" to "at the table", "kitchen_cat"),
        "Other" to AisleLook("Other", Sign.BASKET, Color(0xFF6B4A2B), Color(0xFF9A7652), "Everything else" to "on your way", "grocery_bag"),
        AT_HOME to AisleLook("At home already", Sign.HOUSE, Color(0xFF56642F), Color(0xFF83924F), null, "dutch_oven"),
    )
    val cart = AisleLook("In the cart", Sign.CART, Color(0xFF1F4D3A), Color(0xFF3B7A5D), null, "grocery_bag")

    /** An aisle the family named itself gets a signpost. */
    fun look(aisle: String): AisleLook = known[aisle] ?: AisleLook(aisle, Sign.SIGN, Color(0xFF6B4A2B), Color(0xFF9A7652), null, "day_parsley")
    fun title(aisle: String): String = look(aisle).title
}

/** The round sign over an aisle. */
@Composable
internal fun AisleSign(look: AisleLook, size: Dp, modifier: Modifier = Modifier) = RoundSign(look.sign, if (paperNow.dark) look.dark else look.light, size, modifier)

@Composable
internal fun RoundSign(sign: Sign, color: Color, size: Dp, modifier: Modifier = Modifier) {
    val white = Color(0xFFFBF3E4)
    Canvas(modifier.size(size).painted(color, seed = sign.ordinal * 5 + 2, corner = size / 2, strength = 0.4f, pool = 0.05f).clearAndSetSemantics { }) {
        val (fill, line, cut) = sign.paths
        scale(this.size.width / 48f, pivot = androidx.compose.ui.geometry.Offset.Zero) {
            if (fill != null) { drawPath(fill, white); drawPath(fill, white, style = Stroke(0.5f, join = StrokeJoin.Round)) }
            if (line != null) drawPath(line, white, style = Stroke(sign.pen, cap = StrokeCap.Round, join = StrokeJoin.Round))
            if (cut != null) { if ('a' in sign.cut) drawPath(cut, color); drawPath(cut, color, style = Stroke(sign.knife, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
        }
    }
}
