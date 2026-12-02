package com.bhashalens.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

private const val MIN_SIZE = 0.05f
private val FULL = Rect(0f, 0f, 1f, 1f)
private val DEFAULT_BOX = Rect(0.05f, 0.05f, 0.95f, 0.95f)

/**
 * Full-screen crop: drag the corners (or the middle to move) so only the handwritten Hindi is inside.
 * The box is kept as fractions (0..1) of the image, so it works for any image size.
 */
@Composable
fun CropDialog(
    bitmap: Bitmap,
    onCancel: () -> Unit,
    onCrop: (left: Float, top: Float, right: Float, bottom: Float) -> Unit,
) {
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    var box by remember { mutableStateOf(DEFAULT_BOX) }
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    // 0..3 = corner (top-left, top-right, bottom-right, bottom-left), 4 = move, -1 = nothing
    var dragging by remember { mutableIntStateOf(-1) }

    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize(), color = Color.Black) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "Drag the corners so only the Hindi writing is inside the box.",
                    color = Color.White,
                    style = MaterialTheme.typography.bodyLarge,
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .aspectRatio(bitmap.width.toFloat() / bitmap.height.toFloat())
                            .onSizeChanged { viewSize = it }
                            .pointerInput(Unit) {
                                val touch = 36.dp.toPx()
                                detectDragGestures(
                                    onDragStart = { start ->
                                        val w = viewSize.width.toFloat()
                                        val h = viewSize.height.toFloat()
                                        val corners = listOf(
                                            Offset(box.left * w, box.top * h),
                                            Offset(box.right * w, box.top * h),
                                            Offset(box.right * w, box.bottom * h),
                                            Offset(box.left * w, box.bottom * h),
                                        )
                                        val corner = corners.indexOfFirst { (it - start).getDistance() < touch }
                                        val inside = Rect(box.left * w, box.top * h, box.right * w, box.bottom * h)
                                            .contains(start)
                                        dragging = when {
                                            corner >= 0 -> corner
                                            inside -> 4
                                            else -> -1
                                        }
                                    },
                                    onDragEnd = { dragging = -1 },
                                    onDragCancel = { dragging = -1 },
                                    onDrag = { change, amount ->
                                        change.consume()
                                        val w = viewSize.width.toFloat().coerceAtLeast(1f)
                                        val h = viewSize.height.toFloat().coerceAtLeast(1f)
                                        box = moveBox(box, dragging, amount.x / w, amount.y / h)
                                    },
                                )
                            },
                    ) {
                        Image(
                            bitmap = image,
                            contentDescription = "Image to crop",
                            contentScale = ContentScale.FillBounds,
                            modifier = Modifier.fillMaxSize(),
                        )
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val l = box.left * size.width
                            val t = box.top * size.height
                            val r = box.right * size.width
                            val b = box.bottom * size.height
                            val shade = Color.Black.copy(alpha = 0.55f)
                            drawRect(shade, topLeft = Offset(0f, 0f), size = Size(size.width, t))
                            drawRect(shade, topLeft = Offset(0f, b), size = Size(size.width, size.height - b))
                            drawRect(shade, topLeft = Offset(0f, t), size = Size(l, b - t))
                            drawRect(shade, topLeft = Offset(r, t), size = Size(size.width - r, b - t))
                            drawRect(
                                Color.White,
                                topLeft = Offset(l, t),
                                size = Size(r - l, b - t),
                                style = Stroke(width = 2.dp.toPx()),
                            )
                            val handle = 9.dp.toPx()
                            listOf(Offset(l, t), Offset(r, t), Offset(r, b), Offset(l, b)).forEach { corner ->
                                drawCircle(Color.White, radius = handle, center = corner)
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = { box = FULL }) { Text("Whole image", color = Color.White) }
                    TextButton(onClick = { box = DEFAULT_BOX }) { Text("Reset", color = Color.White) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f)) {
                        Text("Cancel", color = Color.White)
                    }
                    Button(
                        onClick = { onCrop(box.left, box.top, box.right, box.bottom) },
                        modifier = Modifier.weight(1f),
                    ) { Text("Crop & read") }
                }
            }
        }
    }
}

/** Pure geometry: drag a corner (0..3) or move the whole box (4) by dx, dy (fractions). */
internal fun moveBox(box: Rect, handle: Int, dx: Float, dy: Float): Rect = when (handle) {
    0 -> box.copy(
        left = (box.left + dx).coerceIn(0f, box.right - MIN_SIZE),
        top = (box.top + dy).coerceIn(0f, box.bottom - MIN_SIZE),
    )
    1 -> box.copy(
        right = (box.right + dx).coerceIn(box.left + MIN_SIZE, 1f),
        top = (box.top + dy).coerceIn(0f, box.bottom - MIN_SIZE),
    )
    2 -> box.copy(
        right = (box.right + dx).coerceIn(box.left + MIN_SIZE, 1f),
        bottom = (box.bottom + dy).coerceIn(box.top + MIN_SIZE, 1f),
    )
    3 -> box.copy(
        left = (box.left + dx).coerceIn(0f, box.right - MIN_SIZE),
        bottom = (box.bottom + dy).coerceIn(box.top + MIN_SIZE, 1f),
    )
    4 -> {
        val moveX = dx.coerceIn(-box.left, 1f - box.right)
        val moveY = dy.coerceIn(-box.top, 1f - box.bottom)
        Rect(box.left + moveX, box.top + moveY, box.right + moveX, box.bottom + moveY)
    }
    else -> box
}
