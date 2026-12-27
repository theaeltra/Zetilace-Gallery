package com.zetilace.gallery.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoEditTest {
    private val corner = CropArea(0f, 0f, 0.25f, 0.5f)

    @Test
    fun `every orientation of EXIF is kept`() {
        for (exif in 1..8) assertEquals(exif, Turn.of(exif).exif)
        assertEquals(1, Turn.of(0).exif)
    }

    @Test
    fun `turns and flips add up`() {
        assertEquals(6, Turn().turned(1).exif)
        assertEquals(8, Turn().turned(-1).exif)
        assertEquals(2, Turn().mirrored().exif)
        assertEquals(4, PhotoEdit(Turn()).flippedDown().turn.exif)
        // Turned right and then mirrored is the same as mirrored and then turned left.
        assertEquals(Turn().mirrored().turned(-1), Turn().turned(1).mirrored())
        for (exif in 1..8) {
            val edit = PhotoEdit(Turn.of(exif), corner)
            assertEquals(edit, edit.turnedRight().turnedRight().turnedRight().turnedRight())
            assertEquals(edit, edit.turnedRight().turnedLeft())
            assertEquals(edit, edit.flippedAcross().flippedAcross())
            assertEquals(edit, edit.flippedDown().flippedDown())
        }
    }

    @Test
    fun `the same part is kept however the photo is turned`() {
        for (exif in 1..8) {
            val edit = PhotoEdit(Turn.of(exif), corner)
            val area = edit.storedArea(400, 200)
            assertEquals(area, edit.turnedRight().storedArea(400, 200))
            assertEquals(area, edit.turnedLeft().storedArea(400, 200))
            assertEquals(area, edit.flippedAcross().storedArea(400, 200))
            assertEquals(area, edit.flippedDown().storedArea(400, 200))
        }
    }

    @Test
    fun `the seen part is found in the stored photo`() {
        assertEquals(PixelArea(0, 0, 100, 100), PhotoEdit(Turn.of(1), corner).storedArea(400, 200))
        assertEquals(PixelArea(300, 0, 100, 100), PhotoEdit(Turn.of(2), corner).storedArea(400, 200))
        // The top left of what is seen is stored at the bottom left.
        assertEquals(PixelArea(0, 150, 200, 50), PhotoEdit(Turn.of(6), corner).storedArea(400, 200))
        assertEquals(PixelArea(200, 0, 200, 50), PhotoEdit(Turn.of(8), corner).storedArea(400, 200))
        assertEquals(PixelArea(0, 0, 200, 50), PhotoEdit(Turn.of(5), corner).storedArea(400, 200))
        assertEquals(PixelArea(0, 0, 1, 1), PhotoEdit(Turn(), CropArea(0f, 0f, 0f, 0f)).storedArea(5, 5))
    }

    @Test
    fun `copies are named after the photo`() {
        assertEquals("a.b-edited.jpg", editedName("a.b.heic", "jpg"))
        assertEquals("a-edited.jpg", editedName("a-edited.jpg", "jpg"))
        val long = "é".repeat(125)
        assertEquals("$long.jpg", editedName("$long.jpg", "jpg"))
    }

    @Test
    fun `photos are made smaller only if needed`() {
        assertEquals(1, sampleFor(100, 100))
        assertEquals(2, sampleFor(101, 100))
        assertEquals(4, sampleFor(401, 100))
        assertTrue(sampleFor(Long.MAX_VALUE, 0) <= MAX_SAMPLE)
    }
}
