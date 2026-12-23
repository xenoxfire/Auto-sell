package com.example.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Tiny custom vector icons so we avoid depending on the huge material-icons-extended artifact
 * and keep the final APK compact (100 KB - 5 MB target).
 */
object AppIcons {
    val Bot: ImageVector by lazy {
        ImageVector.Builder("Bot", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                fill = SolidColor(Color.Transparent),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(12f, 3f); lineTo(12f, 6f)
                moveTo(6f, 8f); lineTo(18f, 8f)
                quadTo(20f, 8f, 20f, 10f); lineTo(20f, 17f)
                quadTo(20f, 19f, 18f, 19f); lineTo(6f, 19f)
                quadTo(4f, 19f, 4f, 17f); lineTo(4f, 10f)
                quadTo(4f, 8f, 6f, 8f); close()
                moveTo(9f, 13f); lineTo(9.05f, 13f)
                moveTo(15f, 13f); lineTo(15.05f, 13f)
                moveTo(9f, 16f); lineTo(15f, 16f)
            }
        }.build()
    }

    val SheetGrid: ImageVector by lazy {
        ImageVector.Builder("SheetGrid", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                fill = SolidColor(Color.Transparent),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(4f, 5f); lineTo(20f, 5f)
                quadTo(21f, 5f, 21f, 6f); lineTo(21f, 18f)
                quadTo(21f, 19f, 20f, 19f); lineTo(4f, 19f)
                quadTo(3f, 19f, 3f, 18f); lineTo(3f, 6f)
                quadTo(3f, 5f, 4f, 5f); close()
                moveTo(3f, 10f); lineTo(21f, 10f)
                moveTo(3f, 14.5f); lineTo(21f, 14.5f)
                moveTo(9.5f, 5f); lineTo(9.5f, 19f)
            }
        }.build()
    }

    val ChatLog: ImageVector by lazy {
        ImageVector.Builder("ChatLog", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                fill = SolidColor(Color.Transparent),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(4f, 5f); lineTo(20f, 5f)
                quadTo(21f, 5f, 21f, 6f); lineTo(21f, 15f)
                quadTo(21f, 16f, 20f, 16f); lineTo(9f, 16f)
                lineTo(4f, 20f); lineTo(4f, 16f)
                quadTo(3f, 16f, 3f, 15f); lineTo(3f, 6f)
                quadTo(3f, 5f, 4f, 5f); close()
                moveTo(7.5f, 9.5f); lineTo(16.5f, 9.5f)
                moveTo(7.5f, 12.5f); lineTo(13f, 12.5f)
            }
        }.build()
    }

    val Copy: ImageVector by lazy {
        ImageVector.Builder("Copy", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                fill = SolidColor(Color.Transparent),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(9f, 9f); lineTo(19f, 9f)
                quadTo(20f, 9f, 20f, 10f); lineTo(20f, 20f)
                quadTo(20f, 21f, 19f, 21f); lineTo(9f, 21f)
                quadTo(8f, 21f, 8f, 20f); lineTo(8f, 10f)
                quadTo(8f, 9f, 9f, 9f); close()
                moveTo(5f, 15f); lineTo(4f, 15f)
                quadTo(3f, 15f, 3f, 14f); lineTo(3f, 4f)
                quadTo(3f, 3f, 4f, 3f); lineTo(14f, 3f)
                quadTo(15f, 3f, 15f, 4f); lineTo(15f, 5f)
            }
        }.build()
    }

    val StopSquare: ImageVector by lazy {
        ImageVector.Builder("StopSquare", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(7f, 5f); lineTo(17f, 5f)
                quadTo(19f, 5f, 19f, 7f); lineTo(19f, 17f)
                quadTo(19f, 19f, 17f, 19f); lineTo(7f, 19f)
                quadTo(5f, 19f, 5f, 17f); lineTo(5f, 7f)
                quadTo(5f, 5f, 7f, 5f); close()
            }
        }.build()
    }

    val EyeOn: ImageVector by lazy {
        ImageVector.Builder("EyeOn", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                fill = SolidColor(Color.Transparent),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(2f, 12f); quadTo(12f, 4f, 22f, 12f)
                quadTo(12f, 20f, 2f, 12f); close()
                moveTo(15f, 12f)
                arcToRelative(3f, 3f, 0f, true, true, -6f, 0f)
                arcToRelative(3f, 3f, 0f, true, true, 6f, 0f)
            }
        }.build()
    }

    val EyeOff: ImageVector by lazy {
        ImageVector.Builder("EyeOff", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                fill = SolidColor(Color.Transparent),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(3f, 3f); lineTo(21f, 21f)
                moveTo(10.6f, 10.6f); quadTo(12f, 9f, 13.4f, 10.6f)
                moveTo(6.5f, 6.5f); quadTo(3.8f, 8.6f, 2f, 12f)
                quadTo(6.5f, 18.5f, 14f, 17.6f)
                moveTo(17.5f, 17.5f); quadTo(20.2f, 15.4f, 22f, 12f)
                quadTo(17.5f, 5.5f, 10f, 6.4f)
            }
        }.build()
    }

    val CodeBlock: ImageVector by lazy {
        ImageVector.Builder("CodeBlock", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                fill = SolidColor(Color.Transparent),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(8f, 7f); lineTo(3f, 12f); lineTo(8f, 17f)
                moveTo(16f, 7f); lineTo(21f, 12f); lineTo(16f, 17f)
                moveTo(13.5f, 5f); lineTo(10.5f, 19f)
            }
        }.build()
    }

    val ShieldCheck: ImageVector by lazy {
        ImageVector.Builder("ShieldCheck", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                fill = SolidColor(Color.Transparent),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(12f, 3f); lineTo(20f, 6.5f); lineTo(20f, 12f)
                quadTo(20f, 17.5f, 12f, 21f)
                quadTo(4f, 17.5f, 4f, 12f); lineTo(4f, 6.5f); close()
                moveTo(8.5f, 12f); lineTo(11f, 14.5f); lineTo(15.5f, 9.5f)
            }
        }.build()
    }

    val Layers: ImageVector by lazy {
        ImageVector.Builder("Layers", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                fill = SolidColor(Color.Transparent),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(12f, 3f); lineTo(21f, 8f); lineTo(12f, 13f); lineTo(3f, 8f); close()
                moveTo(3f, 12.5f); lineTo(12f, 17.5f); lineTo(21f, 12.5f)
                moveTo(3f, 16.5f); lineTo(12f, 21.5f); lineTo(21f, 16.5f)
            }
        }.build()
    }

    val Bolt: ImageVector by lazy {
        ImageVector.Builder("Bolt", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                fill = SolidColor(Color.Transparent),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(13f, 2f); lineTo(4f, 13f); lineTo(11f, 13f)
                lineTo(10f, 22f); lineTo(20f, 10f); lineTo(13f, 10f); close()
            }
        }.build()
    }
}
