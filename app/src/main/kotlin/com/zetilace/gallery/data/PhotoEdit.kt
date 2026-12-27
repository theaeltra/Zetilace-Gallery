package com.zetilace.gallery.data

import kotlin.math.roundToInt

/** Mirrored from left to right first, then turned clockwise. Covers all orientations of EXIF. */
data class Turn(val quarterTurns: Int = 0, val isMirrored: Boolean = false) {
    val isSideways: Boolean get() = quarterTurns % 2 != 0
    val exif: Int get() = (if (isMirrored) MIRRORED else PLAIN)[quarterTurns]

    fun turned(quarters: Int) = copy(quarterTurns = (quarterTurns + quarters).mod(4))

    /** Mirrors what is seen, so after the turn. */
    fun mirrored() = Turn((-quarterTurns).mod(4), !isMirrored)

    companion object {
        private val PLAIN = listOf(1, 6, 3, 8)
        private val MIRRORED = listOf(2, 7, 4, 5)

        /** Unknown orientations count as upright. */
        fun of(exif: Int): Turn = when (exif) {
            in MIRRORED -> Turn(MIRRORED.indexOf(exif), isMirrored = true)
            in PLAIN -> Turn(PLAIN.indexOf(exif))
            else -> Turn()
        }
    }
}

/** Edges as fractions of the width and the height. */
data class CropArea(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top

    fun turnedRight() = CropArea(1 - bottom, left, 1 - top, right)

    fun turnedLeft() = CropArea(top, 1 - right, bottom, 1 - left)

    fun mirrored() = CropArea(1 - right, top, 1 - left, bottom)

    companion object {
        val All = CropArea(0f, 0f, 1f, 1f)
    }
}

data class PixelArea(val left: Int, val top: Int, val width: Int, val height: Int)

/** [turn] leads from the stored photo to what is seen, and [crop] is the part of that to keep. */
data class PhotoEdit(val turn: Turn, val crop: CropArea = CropArea.All) {
    fun turnedRight() = PhotoEdit(turn.turned(1), crop.turnedRight())

    fun turnedLeft() = PhotoEdit(turn.turned(-1), crop.turnedLeft())

    fun flippedAcross() = PhotoEdit(turn.mirrored(), crop.mirrored())

    fun flippedDown() = PhotoEdit(
        turn.mirrored().turned(2),
        CropArea(crop.left, 1 - crop.bottom, crop.right, 1 - crop.top),
    )

    /** The part to keep of a stored photo with [width] and [height]. Never empty. */
    fun storedArea(width: Int, height: Int): PixelArea {
        var area = crop
        repeat(turn.quarterTurns) { area = area.turnedLeft() }
        if (turn.isMirrored) area = area.mirrored()
        val left = (area.left * width).roundToInt().coerceIn(0, width - 1)
        val top = (area.top * height).roundToInt().coerceIn(0, height - 1)
        val right = (area.right * width).roundToInt().coerceIn(left + 1, width)
        val bottom = (area.bottom * height).roundToInt().coerceIn(top + 1, height)
        return PixelArea(left, top, right - left, bottom - top)
    }
}

/** Tells the copy apart from the photo it was made from, as long as file systems allow for the length. */
internal fun editedName(name: String, extension: String): String {
    val stem = name.substringBeforeLast('.').removeSuffix(EDITED)
    val marked = "$stem$EDITED.$extension"
    return if (marked.encodeToByteArray().size <= MAX_NAME_BYTES) marked else "$stem.$extension"
}

/** The smallest power of two that brings [pixels] down to [limit]. */
internal fun sampleFor(pixels: Long, limit: Long): Int {
    var sample = 1
    while (sample < MAX_SAMPLE && pixels / (sample.toLong() * sample) > limit) sample *= 2
    return sample
}

private const val EDITED = "-edited"
private const val MAX_NAME_BYTES = 255
internal const val MAX_SAMPLE = 64
