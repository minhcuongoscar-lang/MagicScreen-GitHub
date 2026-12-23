package com.magicscreen.trackpad.ui

import android.content.Context
import android.graphics.Typeface

/** Doto for big dotted words, Space Grotesk for everything else. Both are variable fonts. */
object Fonts {
    private var loaded: Array<Typeface>? = null

    private fun all(c: Context) = loaded ?: arrayOf(
        Typeface.Builder(c.assets, "fonts/space_grotesk.ttf").setFontVariationSettings("'wght' 400").build(),
        Typeface.Builder(c.assets, "fonts/space_grotesk.ttf").setFontVariationSettings("'wght' 500").build(),
        Typeface.Builder(c.assets, "fonts/doto.ttf").setFontVariationSettings("'wght' 800, 'ROND' 100").build(),
    ).also { loaded = it }

    fun regular(c: Context) = all(c)[0]
    fun medium(c: Context) = all(c)[1]
    fun dotted(c: Context) = all(c)[2]
}
