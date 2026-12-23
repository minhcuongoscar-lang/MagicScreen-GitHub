package com.magicscreen.trackpad.ui

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import com.magicscreen.trackpad.hid.QuickKey

/** A picture made of dots. [rows] use '#' for a dot. */
class DotGrid(@PublishedApi internal val rows: List<String>) {
    val width = rows.maxOf { it.length }
    val height = rows.size

    constructor(art: String) : this(art.trimIndent().lines())

    fun mirrored() = DotGrid(rows.map { it.padEnd(width, '.').reversed() })

    inline fun each(dot: (Int, Int) -> Unit) =
        rows.forEachIndexed { y, row -> row.forEachIndexed { x, c -> if (c == '#') dot(x, y) } }

    fun draw(canvas: Canvas, left: Float, top: Float, pitch: Float, paint: Paint) {
        rows.forEachIndexed { y, row ->
            row.forEachIndexed { x, c ->
                if (c == '#') canvas.drawCircle(left + (x + 0.5f) * pitch, top + (y + 0.5f) * pitch, pitch * 0.42f, paint)
            }
        }
    }
}

object Icons {
    private val undo = DotGrid("""
        ....#......
        ...#.......
        ..#........
        .########..
        ..#......#.
        ...#......#
        ....#.....#
        ..........#
        .........#.
        ...######..
        ...........""")

    private val all = mapOf(
        QuickKey.BACK to DotGrid("""
            ...........
            .....#.....
            ....#......
            ...#.......
            ..#........
            .##########
            ..#........
            ...#.......
            ....#......
            .....#.....
            ..........."""),
        QuickKey.COPY to DotGrid("""
            #######....
            #.....#....
            #.....#....
            #...#######
            #...#.....#
            #...#.....#
            #####.....#
            ....#.....#
            ....#.....#
            ....#.....#
            ....#######"""),
        QuickKey.PASTE to DotGrid("""
            ...#####...
            .###...###.
            .#.#####.#.
            .#.......#.
            .#...#...#.
            .#...#...#.
            .#.#.#.#.#.
            .#..###..#.
            .#...#...#.
            .#.......#.
            .#########."""),
        QuickKey.CUT to DotGrid("""
            #.........#
            .#.......#.
            ..#.....#..
            ...#...#...
            ....#.#....
            .....#.....
            ....#.#....
            .###...###.
            #..#...#..#
            #..#...#..#
            .##.....##."""),
        QuickKey.UNDO to undo,
        QuickKey.REDO to undo.mirrored(),
        QuickKey.SELECT_ALL to DotGrid("""
            ##.##.##.##
            #.........#
            ...........
            #..#####..#
            #..#####..#
            ...#####...
            #..#####..#
            #..#####..#
            ...........
            #.........#
            ##.##.##.##"""),
        QuickKey.SHOT_AREA to DotGrid("""
            ###.....###
            #.........#
            #.........#
            .....#.....
            .....#.....
            ...#####...
            .....#.....
            .....#.....
            #.........#
            #.........#
            ###.....###"""),
        QuickKey.SHOT_COPY to DotGrid("""
            ###.....###
            #.........#
            #.####....#
            ..#..#.....
            ..#.#####..
            ..#.#...#..
            ..###...#..
            ....#...#..
            #...#####.#
            #.........#
            ###.....###"""),
        QuickKey.SHOT_FULL to DotGrid("""
            ...........
            ...#####...
            .##.....##.
            #.........#
            #...###...#
            #..#...#..#
            #..#...#..#
            #...###...#
            #.........#
            .#########.
            ..........."""),
        QuickKey.SPOTLIGHT to DotGrid("""
            ..####.....
            .#....#....
            #......#...
            #......#...
            #......#...
            #......#...
            .#....#....
            ..####.#...
            ........#..
            .........#.
            ..........#"""),
        QuickKey.SWITCH_APP to DotGrid("""
            .......#...
            ........#..
            .#########.
            ........#..
            .......#...
            ...........
            ...#.......
            ..#........
            .#########.
            ..#........
            ...#......."""),
        QuickKey.ESC to DotGrid("""
            ...#####...
            ..#.....#..
            .#.......#.
            #..#...#..#
            #...#.#...#
            #....#....#
            #...#.#...#
            #..#...#..#
            .#.......#.
            ..#.....#..
            ...#####..."""),
    )

    fun of(key: QuickKey) = all.getValue(key)
}

/** An icon as a drawable, for the chips in the settings. */
class DotDrawable(private val grid: DotGrid, private val size: Int, color: Int) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }

    override fun getIntrinsicWidth() = size
    override fun getIntrinsicHeight() = size
    override fun draw(canvas: Canvas) =
        grid.draw(canvas, bounds.left.toFloat(), bounds.top.toFloat(), size / 11f, paint)
    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
