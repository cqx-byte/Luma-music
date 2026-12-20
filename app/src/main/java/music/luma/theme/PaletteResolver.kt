package music.luma.theme

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** Include song ID and artwork URI in artworkKey. Discard results for an obsolete request. */
data class ResolvedPalette(val artworkKey: String, val global: Palette, val player: Palette)

object PaletteResolver {
    /** Supply a downsampled ARGB cover (e.g. 16x16). Transparent or absent art uses base colors. */
    fun resolvePalette(profile: ThemeProfile, artworkKey: String, pixels: IntArray?): ResolvedPalette {
        val base = readable(profile.basePalette)
        val tint = if (profile.colorMode == ColorMode.FIXED) null else pixels?.let(::dominant)
        val player = if (tint == null) base else readableAccent(readable(base.copy(
            background = blend(base.background, tint, 32),
            surface = blend(base.surface, tint, 24),
            accent = blend(base.accent, tint, 68)
        )))
        return ResolvedPalette(artworkKey, if (profile.colorMode == ColorMode.GLOBAL) player else base, player)
    }

    private fun dominant(pixels: IntArray): Int? {
        val bins = mutableMapOf<Int, Int>()
        for (p in pixels) {
            if (p ushr 24 < 128) continue
            val r = p ushr 16 and 255
            val g = p ushr 8 and 255
            val b = p and 255
            val chroma = maxOf(r, g, b) - minOf(r, g, b)
            val weight = 1 + chroma / 16
            val bin = p and 0x00e0e0e0
            bins[bin] = (bins[bin] ?: 0) + weight
        }
        val winner = bins.maxByOrNull { it.value }?.key ?: return null
        return 0xff101010.toInt() or winner
    }

    private fun blend(a: Int, b: Int, percent: Int): Int {
        fun channel(shift: Int) = (((a ushr shift and 255) * (100 - percent) +
            (b ushr shift and 255) * percent) / 100) shl shift
        return 0xff000000.toInt() or channel(16) or channel(8) or channel(0)
    }

    private fun luminance(color: Int): Double {
        fun linear(shift: Int): Double {
            val s = (color ushr shift and 255) / 255.0
            return if (s <= 0.04045) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * linear(16) + 0.7152 * linear(8) + 0.0722 * linear(0)
    }

    internal fun contrast(a: Int, b: Int): Double {
        val x = luminance(a)
        val y = luminance(b)
        return (max(x, y) + 0.05) / (min(x, y) + 0.05)
    }

    private fun readable(p: Palette): Palette {
        val black = 0xff000000.toInt()
        val white = 0xffffffff.toInt()
        fun fits(color: Int) = contrast(p.background, color) >= 4.5 && contrast(p.surface, color) >= 4.5
        val text = listOf(p.text, black, white).firstOrNull(::fits)
        if (text != null) return p.copy(text = text)
        // Opposite surfaces can have no common foreground. Bring the card closer to the backdrop.
        val best = if (contrast(p.background, black) > contrast(p.background, white)) black else white
        val surface = (10..100 step 10).map { blend(p.surface, p.background, it) }
            .first { contrast(it, best) >= 4.5 }
        return p.copy(surface = surface, text = best)
    }

    private fun readableAccent(p: Palette): Palette {
        fun fits(color: Int) = contrast(p.background, color) >= 4.5 && contrast(p.surface, color) >= 4.5
        if (fits(p.accent)) return p
        val lifted = (10..100 step 10).map { blend(p.accent, p.text, it) }.firstOrNull(::fits) ?: p.text
        return p.copy(accent = lifted)
    }
}
