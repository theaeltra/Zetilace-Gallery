package com.zetilace.gallery.ui.edit

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import com.zetilace.gallery.data.CropArea
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CroppingTest {
    private val middle = CropArea(0.25f, 0.25f, 0.75f, 0.75f)
    private val sides = listOf(-1, 0, 1)

    private fun CropArea.drag(x: Int, y: Int, moveX: Float, moveY: Float, ratio: Float? = null) =
        dragged(CropHandle(x, y), moveX, moveY, ratio, 0.1f, 0.1f)

    private fun assertArea(left: Float, top: Float, right: Float, bottom: Float, area: CropArea) {
        assertEquals(left, area.left, 1e-4f)
        assertEquals(top, area.top, 1e-4f)
        assertEquals(right, area.right, 1e-4f)
        assertEquals(bottom, area.bottom, 1e-4f)
    }

    @Test
    fun `the area moves within the photo`() {
        assertArea(0.35f, 0.15f, 0.85f, 0.65f, middle.drag(0, 0, 0.1f, -0.1f))
        assertArea(0.5f, 0f, 1f, 0.5f, middle.drag(0, 0, 9f, -9f))
    }

    @Test
    fun `edges move on their own`() {
        assertArea(0.1f, 0.25f, 0.75f, 0.9f, middle.drag(-1, 1, -0.15f, 0.15f))
        assertArea(0.65f, 0.25f, 0.75f, 0.75f, middle.drag(-1, 0, 9f, 9f))
    }

    @Test
    fun `the shape is kept`() {
        assertArea(0.25f, 0.25f, 0.95f, 0.95f, middle.drag(1, 1, 0.2f, 0.1f, 1f))
        assertArea(0.15f, 0.15f, 0.85f, 0.85f, middle.drag(1, 0, 0.2f, 0f, 1f))
        for (ratio in listOf(0.5f, 1f, 2f)) {
            for (x in sides) for (y in sides) for (move in listOf(-9f, -0.1f, 0.1f, 9f)) {
                val area = largestArea(ratio).drag(x, y, move, move, ratio)
                assertEquals(ratio, area.width / area.height, 1e-2f)
                assertTrue("$area", area.left >= 0 && area.top >= 0 && area.right <= 1 && area.bottom <= 1)
                assertTrue("$area", area.width >= 0.099f && area.height >= 0.099f)
            }
        }
    }

    @Test
    fun `shapes follow the longer side`() {
        assertNull(CropShape.Free.ratioOn(400, 300))
        assertArea(0f, 0f, 1f, 1f, largestArea(CropShape.FourToThree.ratioOn(400, 300)!!))
        assertArea(0f, 0f, 1f, 1f, largestArea(CropShape.FourToThree.ratioOn(300, 400)!!))
        assertArea(0.125f, 0f, 0.875f, 1f, largestArea(CropShape.Square.ratioOn(400, 300)!!))
        assertArea(0f, 0f, 1f, 1f, largestArea(CropShape.Original.ratioOn(123, 456)!!))
    }

    @Test
    fun `corners, edges and the middle are found`() {
        val box = Rect(100f, 100f, 400f, 400f)
        assertEquals(CropHandle(-1, -1), handleAt(Offset(90f, 110f), box, 30f))
        assertEquals(CropHandle(1, 0), handleAt(Offset(420f, 250f), box, 30f))
        assertEquals(CropHandle(0, 0), handleAt(Offset(250f, 250f), box, 30f))
        assertNull(handleAt(Offset(50f, 250f), box, 30f))
        assertEquals(CropHandle(0, 0), handleAt(Offset(115f, 115f), Rect(100f, 100f, 130f, 130f), 30f))
    }

    @Test
    fun `the photo fits into the room`() {
        assertEquals(Rect(10f, 60f, 210f, 160f), frameOf(400, 200, Size(220f, 220f), 10f))
    }
}
