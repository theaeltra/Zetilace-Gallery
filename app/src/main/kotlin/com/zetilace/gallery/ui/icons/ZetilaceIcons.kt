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

    private const val FOLDER =
        "M3.5 7a2 2 0 0 1 2-2h4l2 2.5h7a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2z"

    private const val HEART =
        "M12 19.5c-4.5-3-8-6-8-10a4.3 4.3 0 0 1 8-2.2a4.3 4.3 0 0 1 8 2.2c0 4-3.5 7-8 10z"

    private const val SPEAKER = "M4 9.5v5h3.5l4.5 4v-13l-4.5 4z"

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

    val Back = icon("Back", "M15 5l-7 7 7 7", autoMirror = true)
    val Share = icon("Share", "M12 15v-11 M8 8l4-4 4 4 M7 12h-2v7.5h14v-7.5h-2")
    val Info = icon("Info", "M3.5 12a8.5 8.5 0 1 0 17 0a8.5 8.5 0 1 0-17 0 M12 11v5.5 M12 7.6v0.2")
    val More = icon(
        "More",
        "M11.4 5.5a0.6 0.6 0 1 0 1.2 0a0.6 0.6 0 1 0-1.2 0 " +
            "M11.4 12a0.6 0.6 0 1 0 1.2 0a0.6 0.6 0 1 0-1.2 0 " +
            "M11.4 18.5a0.6 0.6 0 1 0 1.2 0a0.6 0.6 0 1 0-1.2 0",
    )
    val Play = icon("Play", "M7.5 5v14l11-7z")
    val Pause = icon("Pause", "M8.5 5.5v13 M15.5 5.5v13")
    val Sound = icon("Sound", "$SPEAKER M15.5 9a4.2 4.2 0 0 1 0 6 M18 6.5a7.8 7.8 0 0 1 0 11")
    val Muted = icon("Muted", "$SPEAKER M16 9.5l5 5 M21 9.5l-5 5")
    val Repeat = icon(
        "Repeat",
        "M5 11v-1.5a3 3 0 0 1 3-3h11 M16 3.5l3 3-3 3 M19 13v1.5a3 3 0 0 1-3 3h-11 M8 14.5l-3 3 3 3",
    )

    val Select = icon("Select", "M3.5 12a8.5 8.5 0 1 0 17 0a8.5 8.5 0 1 0-17 0 M8 12.3l2.8 2.7 5.2-5.5")
    val Check = icon("Check", "M5.5 12.5l4.5 4.5 8.5-9.5")
    val Close = icon("Close", "M6 6l12 12 M18 6l-12 12")
    val Add = icon("Add", "M12 5v14 M5 12h14")
    val Edit = icon("Edit", "M4.5 19.5l1-4.5 10.5-10.5 3.5 3.5-10.5 10.5z M13.5 7l3.5 3.5")
    val Copy = icon("Copy", "M8.5 8.5h11v11h-11z M5.5 15.5h-1v-11h11v1")
    val Folder = icon("Folder", FOLDER)
    val Move = icon("Move", "$FOLDER M8.5 13.5h6.5 M12.5 11l2.5 2.5-2.5 2.5")
    val Search = icon("Search", "M4.5 10.5a6 6 0 1 0 12 0a6 6 0 1 0-12 0 M15 15l4.5 4.5")

    val Trash = icon("Trash", "M4.5 7h15 M9 7v-2.5h6v2.5 M6.5 7l1 12.5h9l1-12.5 M10.5 10.5v5.5 M13.5 10.5v5.5")
    val Restore = icon("Restore", "M8 5l-4 4 4 4 M4 9h10a5 5 0 0 1 0 10h-6")

    val TurnLeft = icon("TurnLeft", "M5 12a7 7 0 1 0 2.5-5.4 M7 2.8v4h4")
    val TurnRight = icon("TurnRight", "M19 12a7 7 0 1 1-2.5-5.4 M17 2.8v4h-4")
    val FlipAcross = icon("FlipAcross", "M12 4v16 M9 7l-5.5 10h5.5z M15 7l5.5 10h-5.5z")
    val FlipDown = icon("FlipDown", "M4 12h16 M7 9l10-5.5v5.5z M7 15l10 5.5v-5.5z")

    val Heart = icon("Heart", HEART)
    val HeartFilled = icon("HeartFilled", HEART, isFilled = true)
    val Pin = icon("Pin", "M9 4.5h6l-0.8 6 3.3 3.5h-11l3.3-3.5z M12 14v6")
    val Hidden = icon(
        "Hidden",
        "M3 12c2-3.7 5-6 9-6s7 2.3 9 6c-2 3.7-5 6-9 6s-7-2.3-9-6z M9.2 12a2.8 2.8 0 1 0 5.6 0a2.8 2.8 0 1 0-5.6 0 " +
            "M4.5 19.5l15-15",
    )

    private fun icon(
        name: String,
        path: String,
        autoMirror: Boolean = false,
        isFilled: Boolean = false,
    ): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f, autoMirror = autoMirror)
            .addPath(
                pathData = addPathNodes(path),
                fill = if (isFilled) SolidColor(Color.Black) else null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.75f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
            .build()
}
