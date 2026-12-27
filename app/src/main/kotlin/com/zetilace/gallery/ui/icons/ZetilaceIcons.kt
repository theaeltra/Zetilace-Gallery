package com.zetilace.gallery.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Line icons on a 24 by 24 grid. Colors come from the tint. */
object ZetilaceIcons {
    private const val FRAME =
        "M4 6.5a2 2 0 0 1 2-2h12a2 2 0 0 1 2 2v11a2 2 0 0 1-2 2h-12a2 2 0 0 1-2-2z"

    val Library = icon("Library", "$FRAME M4 16l4.5-4.5 4 4 2.5-2.5 5 4.5 M14.5 9a1 1 0 1 0 2 0a1 1 0 1 0-2 0")
    val Albums = icon(
        "Albums",
        "M3.5 11a2 2 0 0 1 2-2h13a2 2 0 0 1 2 2v7a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2z M5.5 6h13 M8 3h8",
    )
    val PhotoSize = icon(
        "PhotoSize",
        "M4.5 4.5h6v6h-6z M13.5 4.5h6v6h-6z M4.5 13.5h6v6h-6z M13.5 13.5h6v6h-6z",
    )
    val MissingImage = icon("MissingImage", "$FRAME M3 3l18 18")

    private fun icon(name: String, path: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
            .addPath(
                pathData = addPathNodes(path),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.75f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
            .build()
}
