package com.splitwiseclone.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.splitwiseclone.bridge.QrCode
import kotlin.math.ceil

private const val QUIET_ZONE = 4

/** Always black on white with the full quiet zone, in either theme, so any scanner can read it. */
@Composable
fun QrCodeView(
    code: QrCode,
    description: String,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier.aspectRatio(1f).semantics { contentDescription = description }) {
        drawRect(Color.White)
        val cell = size.minDimension / (code.size + QUIET_ZONE * 2)
        // Rounding up avoids hairline gaps between neighbouring modules.
        val module = Size(ceil(cell), ceil(cell))
        code.modules.forEachIndexed { index, bit ->
            if (bit == '1') {
                val column = index % code.size + QUIET_ZONE
                val row = index / code.size + QUIET_ZONE
                drawRect(Color.Black, topLeft = Offset(column * cell, row * cell), size = module)
            }
        }
    }
}
