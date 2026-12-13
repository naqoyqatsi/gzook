package org.gzook.child.launcher

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** The icons of an app's menu and of the settings' list of home apps, drawn like Material Symbols (Apache License 2.0). */
object MenuIcons {
    val Home = icon("Home", "M10,20v-6h4v6h5v-8h3L12,3 2,12h3v8z")
    val Pin = icon(
        "Pin",
        "M16,9V4h1c0.55,0 1,-0.45 1,-1s-0.45,-1 -1,-1H7C6.45,2 6,2.45 6,3s0.45,1 1,1h1v5c0,1.66 -1.34,3 -3,3v2h5.97v7l1,1 1,-1v-7H19v-2c-1.66,0 -3,-1.34 -3,-3z",
    )
    val Rename = icon(
        "Rename",
        "M3,17.25V21h3.75L17.81,9.94l-3.75,-3.75L3,17.25zM20.71,7.04c0.39,-0.39 0.39,-1.02 0,-1.41l-2.34,-2.34c-0.39,-0.39 -1.02,-0.39 -1.41,0l-1.83,1.83 3.75,3.75 1.83,-1.83z",
    )
    val Uninstall = icon("Uninstall", "M6,19c0,1.1 0.9,2 2,2h8c1.1,0 2,-0.9 2,-2V7H6v12zM19,4h-3.5l-1,-1h-5l-1,1H5v2h14V4z")

    val Delete = icon("Delete", "M6,19c0,1.1 0.9,2 2,2h8c1.1,0 2,-0.9 2,-2V7H6v12zM8,9h8v10H8V9zM15.5,4l-1,-1h-5l-1,1H5v2h14V4z")
    val DragHandle = icon(
        "DragHandle",
        "M9,6m-2,0a2,2 0,1 1,4 0a2,2 0,1 1,-4 0M15,6m-2,0a2,2 0,1 1,4 0a2,2 0,1 1,-4 0M9,12m-2,0a2,2 0,1 1,4 0a2,2 0,1 1,-4 0M15,12m-2,0a2,2 0,1 1,4 0a2,2 0,1 1,-4 0M9,18m-2,0a2,2 0,1 1,4 0a2,2 0,1 1,-4 0M15,18m-2,0a2,2 0,1 1,4 0a2,2 0,1 1,-4 0",
    )

    private fun icon(name: String, path: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
            .addPath(PathParser().parsePathString(path).toNodes(), fill = SolidColor(Color.Black))
            .build()
}
