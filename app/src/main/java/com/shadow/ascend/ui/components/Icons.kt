package com.shadow.ascend.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * Outlined 24dp icons, 1.75dp stroke (design.md 2). Drawn here so the app needs no icon
 * library. Tint them with Icon(tint = ...); the white here is only the mask colour.
 */
object AscendIcons {
    private fun icon(name: String, vararg strokes: String, fills: List<String> = emptyList(), width: Float = 1.75f): ImageVector {
        val b = ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        strokes.forEach { d ->
            b.addPath(
                pathData = addPathNodes(d),
                stroke = SolidColor(Color.White),
                strokeLineWidth = width,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
        fills.forEach { d -> b.addPath(pathData = addPathNodes(d), fill = SolidColor(Color.White)) }
        return b.build()
    }

    val Today = icon("today", "M6.5,16 A5.5,5.5 0 0,1 17.5,16", "M3.5,19 L20.5,19", "M12,6.5 L12,8")
    val Plan = icon("plan", "M3.5,19 L8,19 L8,15 L12,15 L12,11 L16,11 L16,7 L20.5,7")
    val Stats = icon("stats", "M6,19 L6,13", "M12,19 L12,5.5", "M18,19 L18,10")
    val Gear = icon(
        "gear",
        "M18.67,9.88 L21.13,10.23 L21.13,13.77 L18.67,14.12 L18.21,15.22 L19.71,17.20 L17.20,19.71 L15.22,18.21 L14.12,18.67 " +
            "L13.77,21.13 L10.23,21.13 L9.88,18.67 L8.78,18.21 L6.80,19.71 L4.29,17.20 L5.79,15.22 L5.33,14.12 L2.87,13.77 " +
            "L2.87,10.23 L5.33,9.88 L5.79,8.78 L4.29,6.80 L6.80,4.29 L8.78,5.79 L9.88,5.33 L10.23,2.87 L13.77,2.87 L14.12,5.33 " +
            "L15.22,5.79 L17.20,4.29 L19.71,6.80 L18.21,8.78 Z",
        "M15,12 A3,3 0 1,1 9,12 A3,3 0 1,1 15,12 Z",
        width = 1.5f,
    )
    val Back = icon("back", "M15,5 L8,12 L15,19")
    val Chevron = icon("chevron", "M9.5,6 L15.5,12 L9.5,18", width = 1.5f)
    val Check = icon("check", "M5,12.5 L10,17.5 L19,7", width = 2f)
    val Cross = icon("cross", "M6.5,6.5 L17.5,17.5", "M17.5,6.5 L6.5,17.5", width = 2f)
    val Backspace = icon("backspace", "M9,6 L19,6 A1.5,1.5 0 0,1 20.5,7.5 L20.5,16.5 A1.5,1.5 0 0,1 19,18 L9,18 L3.5,12 Z", "M12,9.5 L16.5,14", "M16.5,9.5 L12,14")
    val Plus = icon("plus", "M12,5 L12,19", "M5,12 L19,12")
    val Handle = icon("handle", "M5,9 L19,9", "M5,15 L19,15")
    val Torch = icon("torch", "M13,3 L6,13.5 L11.5,13.5 L10.5,21 L18,10 L12.5,10 Z", width = 1.5f)
    val Exclaim = icon("exclaim", "M12,7 L12,13", "M12,16.6 L12,16.7", width = 2.2f)
    val Warn = icon("warn", "M12,4 L21,19.5 L3,19.5 Z", "M12,10 L12,14", "M12,16.8 L12,16.9", width = 1.75f)
    val Play = icon("play", fills = listOf("M8,5.5 L18.5,12 L8,18.5 Z"))
    val Remove = icon("remove", "M7,7 L17,17", "M17,7 L7,17", width = 1.5f)

    val Maths = icon("maths", "M5,8 L11,8", "M8,5 L8,11", "M13.5,8 L19,8", "M5.5,14.5 L10.5,19.5", "M10.5,14.5 L5.5,19.5", "M13.5,15.5 L19,15.5", "M13.5,18.5 L19,18.5")
    val Typing = icon("typing", "M3.5,6.5 L20.5,6.5 L20.5,17.5 L3.5,17.5 Z", "M7,10 L7.1,10", "M10.5,10 L10.6,10", "M14,10 L14.1,10", "M17.5,10 L17.6,10", "M8,14 L16,14")
    val Scan = icon("scan", "M4,9 L4,5 L8,5", "M16,5 L20,5 L20,9", "M20,15 L20,19 L16,19", "M8,19 L4,19 L4,15", "M7,12 L17,12")
    val Steps = icon(
        "steps",
        "M8,3.5 C10,3.5 10.5,6 10.5,8 C10.5,10.5 9.5,12 8,12 C6.5,12 5.5,10.5 5.5,8 C5.5,6 6,3.5 8,3.5 Z",
        "M6.5,14.5 L9.5,14.5",
        "M16,8.5 C18,8.5 18.5,11 18.5,13 C18.5,15.5 17.5,17 16,17 C14.5,17 13.5,15.5 13.5,13 C13.5,11 14,8.5 16,8.5 Z",
        "M14.5,19.5 L17.5,19.5",
        width = 1.5f,
    )
    val Shake = icon("shake", "M9.5,4 L14.5,4 A1.5,1.5 0 0,1 16,5.5 L16,18.5 A1.5,1.5 0 0,1 14.5,20 L9.5,20 A1.5,1.5 0 0,1 8,18.5 L8,5.5 A1.5,1.5 0 0,1 9.5,4 Z", "M4.5,9 L4.5,15", "M19.5,9 L19.5,15")
}
