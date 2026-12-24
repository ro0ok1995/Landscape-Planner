package com.landplanner.lite

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

internal fun formatMeters(value: Float): String = String.format(Locale.US, "%.2f", value)

internal fun String.parseDecimal(): Float? = replace(',', '.').trim().toFloatOrNull()

private const val PREFS_NAME = "land_planner"
private const val KEY_LAND_W = "landW"
private const val KEY_LAND_H = "landH"
private const val KEY_ITEMS = "items"
private const val KEY_SAVED_SHAPES = "saved_shapes"
private const val KEY_BUILTIN_APPEARANCES = "builtin_template_appearances"

internal const val SHAPE_RECT = "RECT"
internal const val SHAPE_BLUE_STANDARD = "BLUE"
internal const val SHAPE_BLUE_WINTER = "BLUE_WINTER"

// Preserved existing approximate geodesic dome top-view footprint polygon.
internal val BLUE_DOME_POLYGON = listOf(
    0.18f to 0f,
    0.82f to 0f,
    1f to 0.22f,
    1f to 0.78f,
    0.82f to 1f,
    0.18f to 1f,
    0f to 0.78f,
    0f to 0.22f
)

internal data class SavedShapeTemplate(
    val id: String,
    val name: String,
    val width: Float,
    val length: Float,
    val tentHeight: Float = 0f,
    val color: Long = 0xFFD8B98D,
    val shapeType: String = SHAPE_RECT,
    val isBuiltIn: Boolean = false,
    val category: String = "",
    val vertices: List<Pair<Float, Float>> = emptyList(),
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val appearance: ShapeAppearance = defaultAppearanceFor(shapeType, color)
)

// Single source of truth for the two existing BLUE dome tent templates.
private val BUILT_IN_BLUE_TEMPLATES = listOf(
    SavedShapeTemplate(
        id = "blue_standard",
        name = "BLUE Standard",
        width = 4.35f,
        length = 5.70f,
        tentHeight = 2.50f,
        color = DEFAULT_BLUE_FILL_COLOR,
        shapeType = SHAPE_BLUE_STANDARD,
        isBuiltIn = true,
        category = "Tents",
        appearance = defaultBlueTentAppearance()
    ),
    SavedShapeTemplate(
        id = "blue_winterization",
        name = "BLUE Winterization",
        width = 5.70f,
        length = 7.55f,
        tentHeight = 2.50f,
        color = DEFAULT_BLUE_FILL_COLOR,
        shapeType = SHAPE_BLUE_WINTER,
        isBuiltIn = true,
        category = "Tents",
        appearance = defaultBlueTentAppearance()
    )
)

private data class PlanItem(
    val id: Long,
    val name: String,
    val width: Float,
    val height: Float, // 2D footprint length in meters (kept as "height" for legacy JSON compatibility)
    val x: Float,
    val y: Float,
    val color: Long = 0xFFD8B98D,
    val shapeType: String = SHAPE_RECT,
    val rotation: Float = 0f,
    val tentHeight: Float = 0f, // Vertical structure height in meters, separate from footprint
    val sourceTemplateId: String = "",
    val vertices: List<Pair<Float, Float>> = emptyList(),
    val appearance: ShapeAppearance = defaultAppearanceFor(shapeType, color)
)

private fun normalizeAngle(degrees: Float): Float {
    val mod = degrees % 360f
    return if (mod < 0f) mod + 360f else mod
}

internal fun isBlueDome(shapeType: String): Boolean =
    shapeType == SHAPE_BLUE_STANDARD || shapeType == SHAPE_BLUE_WINTER

private fun nextItemId(items: List<PlanItem>): Long {
    val maxExisting = items.maxOfOrNull { it.id } ?: 0L
    return maxOf(System.currentTimeMillis(), maxExisting + 1L)
}

private fun rotatedExtents(width: Float, length: Float, rotationDeg: Float): Pair<Float, Float> {
    val rad = rotationDeg * PI / 180.0
    val c = abs(cos(rad)).toFloat()
    val s = abs(sin(rad)).toFloat()
    return (width * c + length * s) to (width * s + length * c)
}

private fun clampPositionToLand(
    x: Float,
    y: Float,
    width: Float,
    length: Float,
    rotationDeg: Float,
    landW: Float,
    landH: Float
): Pair<Float, Float> {
    val norm = normalizeAngle(rotationDeg)
    if (norm == 0f) {
        return x.coerceIn(0f, (landW - width).coerceAtLeast(0f)) to
            y.coerceIn(0f, (landH - length).coerceAtLeast(0f))
    }
    val (extW, extH) = rotatedExtents(width, length, norm)
    val cx = x + width / 2f
    val cy = y + length / 2f
    val minCx = extW / 2f
    val maxCx = landW - extW / 2f
    val minCy = extH / 2f
    val maxCy = landH - extH / 2f
    val clampedCx = if (minCx <= maxCx) cx.coerceIn(minCx, maxCx) else landW / 2f
    val clampedCy = if (minCy <= maxCy) cy.coerceIn(minCy, maxCy) else landH / 2f
    return (clampedCx - width / 2f) to (clampedCy - length / 2f)
}

private data class WorldBounds(
    val minX: Float,
    val maxX: Float,
    val minY: Float,
    val maxY: Float,
    val topAnchorX: Float,
    val bottomAnchorX: Float,
    val leftAnchorY: Float,
    val rightAnchorY: Float
)

private data class BoundaryClearances(
    val top: Float,
    val bottom: Float,
    val left: Float,
    val right: Float
) {
    val hasOverflow: Boolean
        get() = top < -0.001f || bottom < -0.001f || left < -0.001f || right < -0.001f
}

private fun computeWorldBounds(item: PlanItem): WorldBounds {
    val norm = normalizeAngle(item.rotation)
    val cx = item.x + item.width / 2f
    val cy = item.y + item.height / 2f
    val rad = norm * PI / 180.0
    val cosA = cos(rad).toFloat()
    val sinA = sin(rad).toFloat()
    val localPoints = resolveNormalizedVertices(item.shapeType, item.vertices)

    val worldPoints = ArrayList<Pair<Float, Float>>(localPoints.size)
    var minX = Float.POSITIVE_INFINITY
    var maxX = Float.NEGATIVE_INFINITY
    var minY = Float.POSITIVE_INFINITY
    var maxY = Float.NEGATIVE_INFINITY

    for ((nx, ny) in localPoints) {
        val lx = (nx - 0.5f) * item.width
        val ly = (ny - 0.5f) * item.height
        val wx = if (norm == 0f) item.x + nx * item.width else cx + lx * cosA - ly * sinA
        val wy = if (norm == 0f) item.y + ny * item.height else cy + lx * sinA + ly * cosA
        worldPoints.add(wx to wy)
        if (wx < minX) minX = wx
        if (wx > maxX) maxX = wx
        if (wy < minY) minY = wy
        if (wy > maxY) maxY = wy
    }

    // Find the actual outermost edge midpoint (or extreme vertex when rotated/pointed) per side.
    val eps = 1e-3f
    var topSum = 0f
    var topCount = 0
    var bottomSum = 0f
    var bottomCount = 0
    var leftSum = 0f
    var leftCount = 0
    var rightSum = 0f
    var rightCount = 0

    for ((wx, wy) in worldPoints) {
        if (wy <= minY + eps) {
            topSum += wx
            topCount++
        }
        if (wy >= maxY - eps) {
            bottomSum += wx
            bottomCount++
        }
        if (wx <= minX + eps) {
            leftSum += wy
            leftCount++
        }
        if (wx >= maxX - eps) {
            rightSum += wy
            rightCount++
        }
    }

    val topAnchorX = if (topCount > 0) topSum / topCount else (minX + maxX) / 2f
    val bottomAnchorX = if (bottomCount > 0) bottomSum / bottomCount else (minX + maxX) / 2f
    val leftAnchorY = if (leftCount > 0) leftSum / leftCount else (minY + maxY) / 2f
    val rightAnchorY = if (rightCount > 0) rightSum / rightCount else (minY + maxY) / 2f

    return WorldBounds(
        minX = minX,
        maxX = maxX,
        minY = minY,
        maxY = maxY,
        topAnchorX = topAnchorX,
        bottomAnchorX = bottomAnchorX,
        leftAnchorY = leftAnchorY,
        rightAnchorY = rightAnchorY
    )
}

private fun computeBoundaryClearances(
    bounds: WorldBounds,
    landW: Float,
    landH: Float
): BoundaryClearances = BoundaryClearances(
    top = bounds.minY,
    bottom = landH - bounds.maxY,
    left = bounds.minX,
    right = landW - bounds.maxX
)

private fun formatClearanceLabel(distanceMeters: Float): String {
    return if (distanceMeters < -0.001f) {
        "Out ${formatMeters(abs(distanceMeters))} m"
    } else {
        "${formatMeters(distanceMeters.coerceAtLeast(0f))} m"
    }
}

private fun DrawScope.drawBoundaryMeasurements(
    item: PlanItem,
    bounds: WorldBounds,
    clearances: BoundaryClearances,
    ox: Float,
    oy: Float,
    landW: Float,
    landH: Float,
    scale: Float,
    textMeasurer: TextMeasurer
) {
    val plotRight = ox + landW * scale
    val plotBottom = oy + landH * scale
    val boxLeft = ox + bounds.minX * scale
    val boxRight = ox + bounds.maxX * scale
    val boxTop = oy + bounds.minY * scale
    val boxBottom = oy + bounds.maxY * scale

    // Show subtle dashed AABB outline when the selected object is rotated.
    if (normalizeAngle(item.rotation) != 0f) {
        drawRect(
            color = Color(0x991565C0),
            topLeft = Offset(boxLeft, boxTop),
            size = Size(boxRight - boxLeft, boxBottom - boxTop),
            style = Stroke(
                width = 1.5f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
            )
        )
    }

    val topLineX = ox + bounds.topAnchorX * scale
    val bottomLineX = ox + bounds.bottomAnchorX * scale
    val leftLineY = oy + bounds.leftAnchorY * scale
    val rightLineY = oy + bounds.rightAnchorY * scale

    val normalColor = Color(0xFFE65100)
    val overflowColor = Color(0xFFC62828)
    val tickHalf = 5.5f

    fun drawDimensionLabel(text: String, centerX: Float, centerY: Float, color: Color) {
        val measured = textMeasurer.measure(
            text = text,
            style = TextStyle(
                color = color,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            ),
            maxLines = 1
        )
        val padX = 5f
        val padY = 2f
        val pillW = measured.size.width + padX * 2f
        val pillH = measured.size.height + padY * 2f
        val clampedCx = centerX.coerceIn(pillW / 2f + 2f, (size.width - pillW / 2f - 2f).coerceAtLeast(pillW / 2f + 2f))
        val clampedCy = centerY.coerceIn(pillH / 2f + 2f, (size.height - pillH / 2f - 2f).coerceAtLeast(pillH / 2f + 2f))
        val pillLeft = clampedCx - pillW / 2f
        val pillTop = clampedCy - pillH / 2f
        drawRoundRect(
            color = Color.White.copy(alpha = 0.94f),
            topLeft = Offset(pillLeft, pillTop),
            size = Size(pillW, pillH),
            cornerRadius = CornerRadius(5f, 5f)
        )
        drawRoundRect(
            color = color.copy(alpha = 0.65f),
            topLeft = Offset(pillLeft, pillTop),
            size = Size(pillW, pillH),
            cornerRadius = CornerRadius(5f, 5f),
            style = Stroke(width = 1f)
        )
        drawText(
            textLayoutResult = measured,
            topLeft = Offset(clampedCx - measured.size.width / 2f, clampedCy - measured.size.height / 2f)
        )
    }

    fun drawVerticalDimension(lineX: Float, yStart: Float, yEnd: Float, distance: Float, isTopSide: Boolean) {
        val isOverflow = distance < -0.001f
        val color = if (isOverflow) overflowColor else normalColor
        val start = Offset(lineX, yStart)
        val end = Offset(lineX, yEnd)
        // If anchor extends sideways beyond plot edge, draw a faint dashed reference line to the boundary corner.
        if (lineX < ox || lineX > plotRight) {
            val targetX = lineX.coerceIn(ox, plotRight)
            drawLine(
                color = color.copy(alpha = 0.45f),
                start = Offset(targetX, yStart),
                end = Offset(lineX, yStart),
                strokeWidth = 1f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 4f), 0f)
            )
        }
        drawLine(color = color, start = start, end = end, strokeWidth = 2f)
        // Perpendicular endpoint ticks + endpoint dots at both land boundary and actual outer edge.
        drawLine(color, Offset(lineX - tickHalf, yStart), Offset(lineX + tickHalf, yStart), 2f)
        drawLine(color, Offset(lineX - tickHalf, yEnd), Offset(lineX + tickHalf, yEnd), 2f)
        drawCircle(color, radius = 2.8f, center = start)
        drawCircle(color, radius = 2.8f, center = end)
        val span = abs(yEnd - yStart)
        val midY = (yStart + yEnd) / 2f
        val labelY = if (span < 30f) {
            if (isTopSide) min(yStart, yEnd) - 14f else maxOf(yStart, yEnd) + 14f
        } else {
            midY
        }
        drawDimensionLabel(formatClearanceLabel(distance), lineX, labelY, color)
    }

    fun drawHorizontalDimension(lineY: Float, xStart: Float, xEnd: Float, distance: Float, isLeftSide: Boolean) {
        val isOverflow = distance < -0.001f
        val color = if (isOverflow) overflowColor else normalColor
        val start = Offset(xStart, lineY)
        val end = Offset(xEnd, lineY)
        // If anchor extends vertically beyond plot edge, draw a faint dashed reference line to the boundary corner.
        if (lineY < oy || lineY > plotBottom) {
            val targetY = lineY.coerceIn(oy, plotBottom)
            drawLine(
                color = color.copy(alpha = 0.45f),
                start = Offset(xStart, targetY),
                end = Offset(xStart, lineY),
                strokeWidth = 1f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 4f), 0f)
            )
        }
        drawLine(color = color, start = start, end = end, strokeWidth = 2f)
        // Perpendicular endpoint ticks + endpoint dots at both land boundary and actual outer edge.
        drawLine(color, Offset(xStart, lineY - tickHalf), Offset(xStart, lineY + tickHalf), 2f)
        drawLine(color, Offset(xEnd, lineY - tickHalf), Offset(xEnd, lineY + tickHalf), 2f)
        drawCircle(color, radius = 2.8f, center = start)
        drawCircle(color, radius = 2.8f, center = end)
        val span = abs(xEnd - xStart)
        val midX = (xStart + xEnd) / 2f
        val labelY = if (span < 58f) lineY - 14f else lineY
        val labelX = if (span < 58f) {
            if (isLeftSide) min(xStart, xEnd) + 22f else maxOf(xStart, xEnd) - 22f
        } else {
            midX
        }
        drawDimensionLabel(formatClearanceLabel(distance), labelX, labelY, color)
    }

    drawVerticalDimension(topLineX, oy, boxTop, clearances.top, isTopSide = true)
    drawVerticalDimension(bottomLineX, boxBottom, plotBottom, clearances.bottom, isTopSide = false)
    drawHorizontalDimension(leftLineY, ox, boxLeft, clearances.left, isLeftSide = true)
    drawHorizontalDimension(rightLineY, boxRight, plotRight, clearances.right, isLeftSide = false)
}

private fun pointInPolygon(px: Float, py: Float, polygon: List<Pair<Float, Float>>): Boolean {
    var inside = false
    var j = polygon.lastIndex
    for (i in polygon.indices) {
        val (xi, yi) = polygon[i]
        val (xj, yj) = polygon[j]
        val intersects = ((yi > py) != (yj > py)) &&
            (px < (xj - xi) * (py - yi) / ((yj - yi).takeIf { it != 0f } ?: 1e-6f) + xi)
        if (intersects) inside = !inside
        j = i
    }
    return inside
}

private fun hitTestItem(pos: Offset, item: PlanItem, ox: Float, oy: Float, scale: Float): Boolean {
    val w = item.width * scale
    val h = item.height * scale
    val cx = ox + (item.x + item.width / 2f) * scale
    val cy = oy + (item.y + item.height / 2f) * scale
    val dx = pos.x - cx
    val dy = pos.y - cy
    val rad = -normalizeAngle(item.rotation) * PI / 180.0
    val localX = (dx * cos(rad) - dy * sin(rad)).toFloat() + w / 2f
    val localY = (dx * sin(rad) + dy * cos(rad)).toFloat() + h / 2f
    if (localX !in 0f..w || localY !in 0f..h) return false
    return if (isBlueDome(item.shapeType) || item.shapeType == SHAPE_POLYGON || item.shapeType == SHAPE_CIRCLE || item.vertices.size >= 3) {
        val poly = resolveNormalizedVertices(item.shapeType, item.vertices)
        val scaledPoly = poly.map { (it.first * w) to (it.second * h) }
        pointInPolygon(localX, localY, scaledPoly)
    } else {
        true
    }
}

private fun DrawScope.drawPlanShape(
    left: Float,
    top: Float,
    w: Float,
    h: Float,
    appearance: ShapeAppearance,
    shapeType: String,
    rotationDeg: Float,
    isSelected: Boolean,
    label: String? = null,
    textMeasurer: TextMeasurer? = null,
    vertices: List<Pair<Float, Float>> = emptyList()
) {
    val normApp = appearance.normalized()
    val fill = resolveFillColor(normApp)
    val borderColor = resolveBorderColor(normApp)
    val borderStroke = Stroke(width = normApp.borderThickness)
    val selectionHaloWidth = if (normApp.borderEnabled) normApp.borderThickness + 6f else 6f
    val selectionDash = PathEffect.dashPathEffect(floatArrayOf(10f, 6f), 0f)
    val center = Offset(left + w / 2f, top + h / 2f)
    val normRot = normalizeAngle(rotationDeg)

    withTransform({
        rotate(degrees = normRot, pivot = center)
    }) {
        when {
            isBlueDome(shapeType) -> {
                val outline = Path().apply {
                    BLUE_DOME_POLYGON.forEachIndexed { index, pt ->
                        val point = Offset(left + pt.first * w, top + pt.second * h)
                        if (index == 0) moveTo(point.x, point.y) else lineTo(point.x, point.y)
                    }
                    close()
                }
                if (normApp.fillAlpha > 0f) {
                    drawPath(outline, fill)
                }
                val ribColor = if (normApp.borderEnabled) {
                    borderColor.copy(alpha = (normApp.borderAlpha * 0.45f).coerceIn(0f, 1f))
                } else {
                    Color(0xFF0D47A1).copy(alpha = 0.28f)
                }
                drawLine(
                    ribColor,
                    Offset(left + w * 0.5f, top),
                    Offset(left + w * 0.5f, top + h),
                    1.2f
                )
                drawLine(
                    ribColor,
                    Offset(left, top + h * 0.5f),
                    Offset(left + w, top + h * 0.5f),
                    1.2f
                )
                if (normApp.borderEnabled && normApp.borderAlpha > 0f) {
                    drawPath(outline, borderColor, style = borderStroke)
                }
                if (isSelected) {
                    drawPath(outline, Color.White.copy(alpha = 0.80f), style = Stroke(width = selectionHaloWidth))
                    drawPath(outline, Color(0xFF1565C0), style = Stroke(width = 3f, pathEffect = selectionDash))
                }
            }

            shapeType == SHAPE_CIRCLE || shapeType == SHAPE_POLYGON || vertices.size >= 3 -> {
                val poly = resolveNormalizedVertices(shapeType, vertices)
                val outline = Path().apply {
                    poly.forEachIndexed { index, pt ->
                        val point = Offset(left + pt.first * w, top + pt.second * h)
                        if (index == 0) moveTo(point.x, point.y) else lineTo(point.x, point.y)
                    }
                    close()
                }
                if (normApp.fillAlpha > 0f) {
                    drawPath(outline, fill)
                }
                if (normApp.borderEnabled && normApp.borderAlpha > 0f) {
                    drawPath(outline, borderColor, style = borderStroke)
                }
                if (isSelected) {
                    drawPath(outline, Color.White.copy(alpha = 0.80f), style = Stroke(width = selectionHaloWidth))
                    drawPath(outline, Color(0xFF1565C0), style = Stroke(width = 3f, pathEffect = selectionDash))
                }
            }

            else -> {
                if (normApp.fillAlpha > 0f) {
                    drawRect(fill, Offset(left, top), Size(w, h))
                }
                if (normApp.borderEnabled && normApp.borderAlpha > 0f) {
                    drawRect(borderColor, Offset(left, top), Size(w, h), style = borderStroke)
                }
                if (isSelected) {
                    drawRect(Color.White.copy(alpha = 0.80f), Offset(left, top), Size(w, h), style = Stroke(width = selectionHaloWidth))
                    drawRect(Color(0xFF1565C0), Offset(left, top), Size(w, h), style = Stroke(width = 3f, pathEffect = selectionDash))
                }
            }
        }
    }

    if (!label.isNullOrBlank() && textMeasurer != null) {
        val (extW, extH) = rotatedExtents(w, h, normRot)
        val availW = (min(extW, maxOf(w, h)) - 10f).toInt()
        val availH = (extH - 8f).toInt()
        if (availW >= 24 && availH >= 16) {
            val fontSize = when {
                min(w, h) >= 130f -> 11.sp
                min(w, h) >= 85f -> 10.sp
                else -> 8.5.sp
            }
            val measured = textMeasurer.measure(
                text = label,
                style = TextStyle(
                    color = Color(0xFF1A1A1A),
                    fontSize = fontSize,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center
                ),
                overflow = TextOverflow.Ellipsis,
                maxLines = 2,
                constraints = Constraints(
                    maxWidth = availW,
                    maxHeight = availH
                )
            )
            val padX = 6f
            val padY = 3f
            val pillW = measured.size.width + padX * 2f
            val pillH = measured.size.height + padY * 2f
            val pillLeft = center.x - pillW / 2f
            val pillTop = center.y - pillH / 2f
            drawRoundRect(
                color = Color.White.copy(alpha = 0.80f),
                topLeft = Offset(pillLeft, pillTop),
                size = Size(pillW, pillH),
                cornerRadius = CornerRadius(6f, 6f)
            )
            drawText(
                textLayoutResult = measured,
                topLeft = Offset(
                    center.x - measured.size.width / 2f,
                    center.y - measured.size.height / 2f
                )
            )
        }
    }
}

private fun loadItemsFromJson(raw: String?): List<PlanItem> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val shapeType = o.optString("shapeType", SHAPE_RECT)
                val legacyColor = o.optLong("color", 0xFFD8B98D)
                val appearance = readAppearanceFromJson(o, shapeType, legacyColor)
                add(
                    PlanItem(
                        id = o.getLong("id"),
                        name = o.getString("name"),
                        width = o.getDouble("width").toFloat(),
                        height = o.getDouble("height").toFloat(),
                        x = o.getDouble("x").toFloat(),
                        y = o.getDouble("y").toFloat(),
                        color = appearance.fillColor,
                        shapeType = shapeType,
                        rotation = normalizeAngle(o.optDouble("rotation", 0.0).toFloat()),
                        tentHeight = o.optDouble("tentHeight", 0.0).toFloat(),
                        sourceTemplateId = o.optString("sourceTemplateId", ""),
                        vertices = verticesFromJsonArray(o.optJSONArray("vertices")),
                        appearance = appearance
                    )
                )
            }
        }
    }.getOrDefault(emptyList())
}

private fun itemsToJson(items: List<PlanItem>): String {
    val arr = JSONArray()
    items.forEach { p ->
        arr.put(JSONObject().apply {
            put("id", p.id)
            put("name", p.name)
            put("width", p.width)
            put("height", p.height)
            put("x", p.x)
            put("y", p.y)
            put("shapeType", p.shapeType)
            put("rotation", normalizeAngle(p.rotation))
            put("tentHeight", p.tentHeight)
            put("sourceTemplateId", p.sourceTemplateId)
            if (p.vertices.isNotEmpty()) {
                put("vertices", verticesToJsonArray(p.vertices))
            }
            writeAppearanceToJson(this, p.appearance)
        })
    }
    return arr.toString()
}

private fun loadCustomTemplates(raw: String?): List<SavedShapeTemplate> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val shapeType = o.optString("shapeType", SHAPE_RECT)
                val legacyColor = o.optLong("color", 0xFFD8B98D)
                val appearance = readAppearanceFromJson(o, shapeType, legacyColor)
                add(
                    SavedShapeTemplate(
                        id = o.getString("id"),
                        name = o.getString("name"),
                        width = o.getDouble("width").toFloat(),
                        length = o.getDouble("length").toFloat(),
                        tentHeight = o.optDouble("tentHeight", 0.0).toFloat(),
                        color = appearance.fillColor,
                        shapeType = shapeType,
                        isBuiltIn = false,
                        category = o.optString("category", ""),
                        vertices = verticesFromJsonArray(o.optJSONArray("vertices")),
                        createdAt = o.optLong("createdAt", 0L),
                        updatedAt = o.optLong("updatedAt", 0L),
                        appearance = appearance
                    )
                )
            }
        }
    }.getOrDefault(emptyList())
}

private fun customTemplatesToJson(templates: List<SavedShapeTemplate>): String {
    val arr = JSONArray()
    templates.filterNot { it.isBuiltIn }.forEach { t ->
        arr.put(JSONObject().apply {
            put("id", t.id)
            put("name", t.name)
            put("width", t.width)
            put("length", t.length)
            put("tentHeight", t.tentHeight)
            put("shapeType", t.shapeType)
            put("category", t.category)
            if (t.vertices.isNotEmpty()) {
                put("vertices", verticesToJsonArray(t.vertices))
            }
            put("createdAt", t.createdAt)
            put("updatedAt", t.updatedAt)
            writeAppearanceToJson(this, t.appearance)
        })
    }
    return arr.toString()
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { PlannerScreen() } }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlannerScreen() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(PREFS_NAME, 0) }
    var landW by remember { mutableFloatStateOf(prefs.getFloat(KEY_LAND_W, 10f)) }
    var landH by remember { mutableFloatStateOf(prefs.getFloat(KEY_LAND_H, 15f)) }
    val items = remember { mutableStateListOf<PlanItem>() }
    val customTemplates = remember { mutableStateListOf<SavedShapeTemplate>() }
    val builtinAppearances = remember { mutableStateMapOf<String, ShapeAppearance>() }
    var selectedId by remember { mutableStateOf<Long?>(null) }
    var dialog by remember { mutableStateOf("") }
    var showSavedShapes by remember { mutableStateOf(false) }
    var showShapeBuilder by remember { mutableStateOf(false) }
    var editingAppearanceItemId by remember { mutableStateOf<Long?>(null) }
    var editingAppearanceTemplate by remember { mutableStateOf<SavedShapeTemplate?>(null) }
    var savedShapesError by remember { mutableStateOf("") }

    var name by remember { mutableStateOf("") }
    var itemW by remember { mutableStateOf("2") }
    var itemH by remember { mutableStateOf("2") }
    var itemX by remember { mutableStateOf("0") }
    var itemY by remember { mutableStateOf("0") }
    var itemRot by remember { mutableStateOf("0") }
    var itemAspectRatio by remember { mutableFloatStateOf(1f) }
    var lockRatio by remember { mutableStateOf(true) }

    var editLandW by remember { mutableStateOf(landW.toString()) }
    var editLandH by remember { mutableStateOf(landH.toString()) }
    var status by remember { mutableStateOf("جاهز") }

    val savedLibrary by remember {
        derivedStateOf {
            val builtIns = BUILT_IN_BLUE_TEMPLATES.map { base ->
                val override = builtinAppearances[base.id]
                if (override != null) {
                    val norm = override.normalized()
                    base.copy(color = norm.fillColor, appearance = norm)
                } else base
            }
            customTemplates + builtIns
        }
    }

    fun savePlan() {
        prefs.edit()
            .putFloat(KEY_LAND_W, landW)
            .putFloat(KEY_LAND_H, landH)
            .putString(KEY_ITEMS, itemsToJson(items))
            .apply()
        status = "تم حفظ التصميم"
    }

    fun saveCustomTemplates() {
        prefs.edit().putString(KEY_SAVED_SHAPES, customTemplatesToJson(customTemplates)).apply()
    }

    fun saveBuiltinAppearances() {
        prefs.edit().putString(KEY_BUILTIN_APPEARANCES, builtinAppearancesToJson(builtinAppearances)).apply()
    }

    fun applyAppearanceToTemplateId(templateId: String, newAppearance: ShapeAppearance) {
        val norm = newAppearance.normalized()
        val customIdx = customTemplates.indexOfFirst { it.id == templateId }
        if (customIdx >= 0) {
            val existing = customTemplates[customIdx]
            customTemplates[customIdx] = existing.copy(
                color = norm.fillColor,
                appearance = norm,
                updatedAt = System.currentTimeMillis()
            )
            saveCustomTemplates()
            status = "تم تحديث مظهر القالب ${existing.name}"
        } else if (BUILT_IN_BLUE_TEMPLATES.any { it.id == templateId }) {
            builtinAppearances[templateId] = norm
            saveBuiltinAppearances()
            val tName = BUILT_IN_BLUE_TEMPLATES.first { it.id == templateId }.name
            status = "تم تحديث مظهر القالب $tName"
        }
    }

    fun placeTemplate(template: SavedShapeTemplate) {
        if (template.width > landW || template.length > landH) {
            val msg = "أبعاد الأرض أصغر من ${template.name}؛ كبّر الأرض أولاً"
            savedShapesError = msg
            status = msg
            return
        }
        savedShapesError = ""
        val existingCount = items.count { it.sourceTemplateId == template.id }
        val maxX = (landW - template.width).coerceAtLeast(0f)
        val maxY = (landH - template.length).coerceAtLeast(0f)
        val offsetStep = existingCount * 0.6f
        val startX = if (maxX > 0f) offsetStep % (maxX + 0.01f) else 0f
        val startY = if (maxY > 0f) offsetStep % (maxY + 0.01f) else 0f
        val (px, py) = clampPositionToLand(
            startX, startY, template.width, template.length, 0f, landW, landH
        )
        val copiedAppearance = template.appearance.normalized()
        val newItem = PlanItem(
            id = nextItemId(items),
            name = template.name,
            width = template.width,
            height = template.length,
            x = px,
            y = py,
            color = copiedAppearance.fillColor,
            shapeType = template.shapeType,
            rotation = 0f,
            tentHeight = template.tentHeight,
            sourceTemplateId = template.id,
            vertices = template.vertices.toList(),
            appearance = copiedAppearance
        )
        items.add(newItem)
        selectedId = newItem.id
        showSavedShapes = false
        status = "تمت إضافة ${template.name} إلى مساحة العمل"
    }

    LaunchedEffect(Unit) {
        items.addAll(loadItemsFromJson(prefs.getString(KEY_ITEMS, null)))
        customTemplates.addAll(loadCustomTemplates(prefs.getString(KEY_SAVED_SHAPES, null)))
        builtinAppearances.putAll(loadBuiltinAppearances(prefs.getString(KEY_BUILTIN_APPEARANCES, null)))
    }

    val selected = items.firstOrNull { it.id == selectedId }

    Column(
        Modifier
            .fillMaxSize()
            .background(Color(0xFFF5F5F5))
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(12.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("مخطط الأرض", style = MaterialTheme.typography.headlineSmall)
                Text("Land Planner Lite · 2D", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
            }
            Button(onClick = { savePlan() }) { Text("حفظ") }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(onClick = {
                editLandW = landW.toString()
                editLandH = landH.toString()
                dialog = "land"
            }) { Text("أبعاد الأرض") }
            Button(onClick = {
                name = ""
                itemW = "2"
                itemH = "2"
                itemX = "0"
                itemY = "0"
                itemRot = "0"
                lockRatio = false
                dialog = "add"
            }) { Text("+ إضافة عنصر") }
            OutlinedButton(onClick = {
                savedShapesError = ""
                showSavedShapes = true
            }) { Text("My Shapes / أشكالي") }
        }
        Spacer(Modifier.height(8.dp))
        Text("الأرض: ${"%.2f".format(landW)} × ${"%.2f".format(landH)} متر  |  المساحة: ${"%.2f".format(landW * landH)} م²")
        Spacer(Modifier.height(4.dp))
        Text(
            "اسحب العناصر بإصبعك. اضغط على عنصر لتحديده.",
            style = MaterialTheme.typography.bodySmall,
            color = Color.DarkGray
        )
        Spacer(Modifier.height(6.dp))
        val textMeasurer = rememberTextMeasurer()
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(Color.White)
                .border(1.dp, Color(0xFFDDDDDD))
        ) {
            Canvas(
                Modifier
                    .fillMaxSize()
                    .pointerInput(landW, landH) {
                        detectTapGestures { pos ->
                            val scale = min(size.width / landW, size.height / landH)
                            val ox = (size.width - landW * scale) / 2f
                            val oy = (size.height - landH * scale) / 2f
                            selectedId = items.asReversed().firstOrNull { p ->
                                hitTestItem(pos, p, ox, oy, scale)
                            }?.id
                        }
                    }
                    .pointerInput(landW, landH) {
                        detectDragGestures(
                            onDragStart = { pos ->
                                val scale = min(size.width / landW, size.height / landH)
                                val ox = (size.width - landW * scale) / 2f
                                val oy = (size.height - landH * scale) / 2f
                                selectedId = items.asReversed().firstOrNull { p ->
                                    hitTestItem(pos, p, ox, oy, scale)
                                }?.id
                            },
                            onDrag = { change, drag ->
                                val id = selectedId
                                val scale = min(size.width / landW, size.height / landH)
                                if (id != null && scale > 0f) {
                                    val index = items.indexOfFirst { it.id == id }
                                    if (index >= 0) {
                                        val p = items[index]
                                        val (nx, ny) = clampPositionToLand(
                                            p.x + drag.x / scale,
                                            p.y + drag.y / scale,
                                            p.width,
                                            p.height,
                                            p.rotation,
                                            landW,
                                            landH
                                        )
                                        items[index] = p.copy(x = nx, y = ny)
                                    }
                                }
                                change.consume()
                            }
                        )
                    }
            ) {
                val scale = min(size.width / landW, size.height / landH)
                val plotW = landW * scale
                val plotH = landH * scale
                val ox = (size.width - plotW) / 2f
                val oy = (size.height - plotH) / 2f
                for (x in 0..landW.toInt()) {
                    val px = ox + x * scale
                    drawLine(Color(0xFFEAEAEA), Offset(px, oy), Offset(px, oy + plotH), 1f)
                }
                for (y in 0..landH.toInt()) {
                    val py = oy + y * scale
                    drawLine(Color(0xFFEAEAEA), Offset(ox, py), Offset(ox + plotW, py), 1f)
                }
                drawRect(Color(0xFF333333), Offset(ox, oy), Size(plotW, plotH), style = Stroke(3f))
                items.forEach { p ->
                    drawPlanShape(
                        left = ox + p.x * scale,
                        top = oy + p.y * scale,
                        w = p.width * scale,
                        h = p.height * scale,
                        appearance = p.appearance,
                        shapeType = p.shapeType,
                        rotationDeg = p.rotation,
                        isSelected = p.id == selectedId,
                        label = p.name,
                        textMeasurer = textMeasurer,
                        vertices = p.vertices
                    )
                }
                val selectedItem = items.firstOrNull { it.id == selectedId }
                if (selectedItem != null && scale > 0f) {
                    val worldBounds = computeWorldBounds(selectedItem)
                    val clearances = computeBoundaryClearances(worldBounds, landW, landH)
                    drawBoundaryMeasurements(
                        item = selectedItem,
                        bounds = worldBounds,
                        clearances = clearances,
                        ox = ox,
                        oy = oy,
                        landW = landW,
                        landH = landH,
                        scale = scale,
                        textMeasurer = textMeasurer
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        if (selected != null) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "العنصر المحدد: ${selected.name}",
                        style = MaterialTheme.typography.titleMedium
                    )
                    val heightPart = if (selected.tentHeight > 0f) {
                        "  |  الارتفاع: ${"%.2f".format(selected.tentHeight)} م"
                    } else ""
                    Text(
                        "العرض ${"%.2f".format(selected.width)} × الطول ${"%.2f".format(selected.height)} م$heightPart",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        "الموقع: ${"%.2f".format(selected.x)}, ${"%.2f".format(selected.y)} م  |  الدوران: ${selected.rotation.toInt()}°",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.DarkGray
                    )
                    val selectedClearances = computeBoundaryClearances(computeWorldBounds(selected), landW, landH)
                    val clearanceSummary = "Top: ${formatClearanceLabel(selectedClearances.top)} · " +
                        "Bottom: ${formatClearanceLabel(selectedClearances.bottom)} · " +
                        "Left: ${formatClearanceLabel(selectedClearances.left)} · " +
                        "Right: ${formatClearanceLabel(selectedClearances.right)}"
                    Text(
                        clearanceSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (selectedClearances.hasOverflow) Color(0xFFC62828) else Color(0xFFE65100),
                        fontWeight = FontWeight.Medium
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        OutlinedButton(onClick = {
                            name = selected.name
                            itemW = formatMeters(selected.width)
                            itemH = formatMeters(selected.height)
                            itemX = formatMeters(selected.x)
                            itemY = formatMeters(selected.y)
                            itemRot = selected.rotation.toInt().toString()
                            itemAspectRatio = if (selected.height > 0f) selected.width / selected.height else 1f
                            lockRatio = isBlueDome(selected.shapeType)
                            dialog = "edit"
                        }) { Text("تعديل") }
                        OutlinedButton(onClick = {
                            val idx = items.indexOfFirst { it.id == selected.id }
                            if (idx >= 0) {
                                val nextRot = normalizeAngle(selected.rotation + 90f)
                                val (nx, ny) = clampPositionToLand(
                                    selected.x, selected.y,
                                    selected.width, selected.height,
                                    nextRot, landW, landH
                                )
                                items[idx] = selected.copy(rotation = nextRot, x = nx, y = ny)
                                status = "تم تدوير العنصر إلى ${nextRot.toInt()}°"
                            }
                        }) { Text("↻ 90°") }
                        OutlinedButton(onClick = {
                            val (nx, ny) = clampPositionToLand(
                                selected.x + 0.4f,
                                selected.y + 0.4f,
                                selected.width,
                                selected.height,
                                selected.rotation,
                                landW,
                                landH
                            )
                            val copy = selected.copy(
                                id = nextItemId(items),
                                x = nx,
                                y = ny
                            )
                            items.add(copy)
                            selectedId = copy.id
                            status = "تم نسخ العنصر"
                        }) { Text("نسخ") }
                        OutlinedButton(onClick = {
                            items.removeAll { it.id == selected.id }
                            selectedId = null
                            status = "تم حذف العنصر"
                        }) { Text("حذف") }
                        OutlinedButton(onClick = {
                            editingAppearanceItemId = selected.id
                        }) { Text("المظهر") }
                        OutlinedButton(onClick = {
                            val now = System.currentTimeMillis()
                            val savedApp = selected.appearance.normalized()
                            val template = SavedShapeTemplate(
                                id = "custom_${now}_${customTemplates.size}",
                                name = selected.name,
                                width = selected.width,
                                length = selected.height,
                                tentHeight = selected.tentHeight,
                                color = savedApp.fillColor,
                                shapeType = selected.shapeType,
                                isBuiltIn = false,
                                category = "",
                                vertices = selected.vertices.toList(),
                                createdAt = now,
                                updatedAt = now,
                                appearance = savedApp
                            )
                            customTemplates.add(template)
                            saveCustomTemplates()
                            status = "تم حفظ ${template.name} في My Shapes"
                        }) { Text("حفظ كقالب") }
                    }
                }
            }
        } else {
            Text("لم يتم تحديد عنصر", color = Color.Gray)
        }
        Spacer(Modifier.height(4.dp))
        Text(status, style = MaterialTheme.typography.bodySmall, color = Color(0xFF47734B))
    }

    if (showSavedShapes) {
        SavedShapesDialog(
            templates = savedLibrary,
            errorMessage = savedShapesError,
            onDismiss = {
                savedShapesError = ""
                showSavedShapes = false
            },
            onCreateNewShape = {
                savedShapesError = ""
                showShapeBuilder = true
            },
            onAddToWorkspace = { template -> placeTemplate(template) },
            onEditAppearance = { template ->
                editingAppearanceTemplate = template
            },
            onDeleteCustom = { template ->
                if (!template.isBuiltIn) {
                    customTemplates.removeAll { it.id == template.id }
                    saveCustomTemplates()
                }
            }
        )
    }

    if (showShapeBuilder) {
        CustomShapeBuilderDialog(
            onDismiss = { showShapeBuilder = false },
            onSaveTemplate = { template ->
                customTemplates.add(0, template)
                saveCustomTemplates()
                showShapeBuilder = false
                showSavedShapes = true
                status = "تم حفظ الشكل ${template.name} في أشكالي"
            }
        )
    }

    val appearanceTargetItem = items.firstOrNull { it.id == editingAppearanceItemId }
    if (appearanceTargetItem != null) {
        val sourceTemplateExists = appearanceTargetItem.sourceTemplateId.isNotBlank() &&
            savedLibrary.any { it.id == appearanceTargetItem.sourceTemplateId }
        val sourceTemplateName = savedLibrary.firstOrNull {
            it.id == appearanceTargetItem.sourceTemplateId
        }?.name ?: ""
        ShapeAppearanceDialog(
            title = "Appearance: ${appearanceTargetItem.name}",
            subtitle = "تخصيص مظهر هذا العنصر فقط (مستقل)",
            initialAppearance = appearanceTargetItem.appearance,
            shapeType = appearanceTargetItem.shapeType,
            vertices = appearanceTargetItem.vertices,
            widthMeters = appearanceTargetItem.width,
            lengthMeters = appearanceTargetItem.height,
            saveToTemplateLabel = if (sourceTemplateExists) {
                "Save Appearance to Template ($sourceTemplateName)"
            } else null,
            saveToTemplateConfirmMessage = if (sourceTemplateExists) {
                "Update the default appearance of \"$sourceTemplateName\" for future placements? Other already placed objects will stay unchanged."
            } else null,
            onDismiss = { editingAppearanceItemId = null },
            onApply = { updatedAppearance ->
                val idx = items.indexOfFirst { it.id == appearanceTargetItem.id }
                if (idx >= 0) {
                    val norm = updatedAppearance.normalized()
                    items[idx] = items[idx].copy(color = norm.fillColor, appearance = norm)
                    status = "تم تحديث مظهر ${appearanceTargetItem.name}"
                }
                editingAppearanceItemId = null
            },
            onSaveToTemplate = if (sourceTemplateExists) {
                { updatedAppearance ->
                    val norm = updatedAppearance.normalized()
                    val idx = items.indexOfFirst { it.id == appearanceTargetItem.id }
                    if (idx >= 0) {
                        items[idx] = items[idx].copy(color = norm.fillColor, appearance = norm)
                    }
                    applyAppearanceToTemplateId(appearanceTargetItem.sourceTemplateId, norm)
                    editingAppearanceItemId = null
                }
            } else null
        )
    }

    val appearanceTargetTemplate = editingAppearanceTemplate
    if (appearanceTargetTemplate != null) {
        ShapeAppearanceDialog(
            title = "Template: ${appearanceTargetTemplate.name}",
            subtitle = if (appearanceTargetTemplate.isBuiltIn) {
                "تعديل المظهر الافتراضي للقالب المدمج (الأبعاد والهندسة محفوظة)"
            } else {
                "تعديل مظهر القالب المحفوظ"
            },
            initialAppearance = appearanceTargetTemplate.appearance,
            shapeType = appearanceTargetTemplate.shapeType,
            vertices = appearanceTargetTemplate.vertices,
            widthMeters = appearanceTargetTemplate.width,
            lengthMeters = appearanceTargetTemplate.length,
            onDismiss = { editingAppearanceTemplate = null },
            onApply = { updatedAppearance ->
                applyAppearanceToTemplateId(appearanceTargetTemplate.id, updatedAppearance)
                editingAppearanceTemplate = null
            }
        )
    }

    if (dialog == "land") AlertDialog(
        onDismissRequest = { dialog = "" },
        title = { Text("أبعاد الأرض بالمتر") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField("العرض", editLandW) { editLandW = it }
                NumberField("الطول", editLandH) { editLandH = it }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val w = editLandW.parseDecimal()
                val h = editLandH.parseDecimal()
                if (w != null && h != null && w > 0f && h > 0f) {
                    landW = w
                    landH = h
                    items.indices.forEach { i ->
                        val p = items[i]
                        val (nx, ny) = clampPositionToLand(
                            p.x, p.y, p.width, p.height, p.rotation, w, h
                        )
                        items[i] = p.copy(x = nx, y = ny)
                    }
                    dialog = ""
                }
            }) { Text("اعتماد") }
        },
        dismissButton = { TextButton(onClick = { dialog = "" }) { Text("إلغاء") } }
    )

    if (dialog == "add" || dialog == "edit") {
        val editing = dialog == "edit"
        AlertDialog(
            onDismissRequest = { dialog = "" },
            title = { Text(if (editing) "تعديل العنصر" else "إضافة عنصر") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("اسم العنصر") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    NumberField("العرض بالمتر", itemW) { newVal ->
                        itemW = newVal
                        if (editing && lockRatio) {
                            val w = newVal.parseDecimal()
                            if (w != null && w > 0f && itemAspectRatio > 0f) {
                                itemH = formatMeters(w / itemAspectRatio)
                            }
                        }
                    }
                    NumberField("الطول بالمتر", itemH) { newVal ->
                        itemH = newVal
                        if (editing && lockRatio) {
                            val h = newVal.parseDecimal()
                            if (h != null && h > 0f && itemAspectRatio > 0f) {
                                itemW = formatMeters(h * itemAspectRatio)
                            }
                        }
                    }
                    if (editing) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = lockRatio,
                                onCheckedChange = { checked ->
                                    lockRatio = checked
                                    val w = itemW.parseDecimal()
                                    val h = itemH.parseDecimal()
                                    if (checked && w != null && h != null && h > 0f) {
                                        itemAspectRatio = w / h
                                    }
                                }
                            )
                            Text("الحفاظ على النسبة", style = MaterialTheme.typography.bodySmall)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.weight(1f)) {
                                NumberField("الموقع X (م)", itemX) { itemX = it }
                            }
                            Box(Modifier.weight(1f)) {
                                NumberField("الموقع Y (م)", itemY) { itemY = it }
                            }
                        }
                        NumberField("الدوران (درجة)", itemRot) { itemRot = it }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(onClick = {
                                val r = itemRot.parseDecimal() ?: 0f
                                itemRot = normalizeAngle(r - 90f).toInt().toString()
                            }) { Text("-90°") }
                            OutlinedButton(onClick = {
                                val r = itemRot.parseDecimal() ?: 0f
                                itemRot = normalizeAngle(r + 15f).toInt().toString()
                            }) { Text("+15°") }
                            OutlinedButton(onClick = {
                                val r = itemRot.parseDecimal() ?: 0f
                                itemRot = normalizeAngle(r + 90f).toInt().toString()
                            }) { Text("+90°") }
                        }
                        val heightInfo = selected?.tentHeight ?: 0f
                        if (heightInfo > 0f) {
                            Text(
                                "الارتفاع (خارجي): ${formatMeters(heightInfo)} متر",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.DarkGray
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val w = itemW.parseDecimal()
                    val h = itemH.parseDecimal()
                    if (name.isNotBlank() && w != null && h != null && w > 0f && h > 0f && w <= landW && h <= landH) {
                        if (editing) {
                            val index = items.indexOfFirst { it.id == selectedId }
                            if (index >= 0) {
                                val p = items[index]
                                val rawX = itemX.parseDecimal() ?: p.x
                                val rawY = itemY.parseDecimal() ?: p.y
                                val rot = normalizeAngle(itemRot.parseDecimal() ?: p.rotation)
                                val (nx, ny) = clampPositionToLand(rawX, rawY, w, h, rot, landW, landH)
                                items[index] = p.copy(
                                    name = name.trim(),
                                    width = w,
                                    height = h,
                                    x = nx,
                                    y = ny,
                                    rotation = rot
                                )
                                status = "تم تحديث العنصر"
                            }
                        } else {
                            val p = PlanItem(
                                id = nextItemId(items),
                                name = name.trim(),
                                width = w,
                                height = h,
                                x = 0f,
                                y = 0f
                            )
                            items.add(p)
                            selectedId = p.id
                            status = "تمت إضافة العنصر"
                        }
                        dialog = ""
                    }
                }) { Text("اعتماد") }
            },
            dismissButton = { TextButton(onClick = { dialog = "" }) { Text("إلغاء") } }
        )
    }
}

@Composable
private fun SavedShapesDialog(
    templates: List<SavedShapeTemplate>,
    errorMessage: String,
    onDismiss: () -> Unit,
    onCreateNewShape: () -> Unit,
    onAddToWorkspace: (SavedShapeTemplate) -> Unit,
    onEditAppearance: (SavedShapeTemplate) -> Unit,
    onDeleteCustom: (SavedShapeTemplate) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("My Shapes / أشكالي") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onCreateNewShape,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("+ Create New Shape / + إنشاء شكل جديد")
                }
                if (errorMessage.isNotBlank()) {
                    Text(
                        errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 400.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                items(templates, key = { it.id }) { template ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        tonalElevation = 1.dp,
                        color = Color(0xFFFAFAFA)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, Color(0xFFE0E0E0), RoundedCornerShape(10.dp))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(64.dp)
                                        .background(Color.White, RoundedCornerShape(8.dp))
                                        .border(1.dp, Color(0xFFE5E5E5), RoundedCornerShape(8.dp))
                                        .padding(6.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    ShapePreviewCanvas(template)
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        template.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    if (template.category.isNotBlank()) {
                                        Text(
                                            template.category,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color(0xFF1565C0)
                                        )
                                    }
                                    Text(
                                        "Width: ${formatMeters(template.width)} m · Length: ${formatMeters(template.length)} m",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.DarkGray
                                    )
                                    if (template.tentHeight > 0f) {
                                        Text(
                                            "Height: ${formatMeters(template.tentHeight)} m",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color.Gray
                                        )
                                    } else {
                                        val verts = resolveNormalizedVertices(template.shapeType, template.vertices)
                                        val perim = if (template.shapeType == SHAPE_CIRCLE) {
                                            (2.0 * PI * (template.width / 2f)).toFloat()
                                        } else {
                                            polygonPerimeterMeters(verts, template.width, template.length)
                                        }
                                        val area = polygonAreaSquareMeters(
                                            verts, template.width, template.length, template.shapeType
                                        )
                                        Text(
                                            "Perimeter: ${formatMeters(perim)} m · Area: ${formatMeters(area)} m²",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color.Gray
                                        )
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Button(
                                    onClick = { onAddToWorkspace(template) },
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                                ) {
                                    Text("Add", fontSize = 13.sp)
                                }
                                OutlinedButton(
                                    onClick = { onEditAppearance(template) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                                ) {
                                    Text("المظهر", fontSize = 12.sp)
                                }
                                if (!template.isBuiltIn) {
                                    TextButton(onClick = { onDeleteCustom(template) }) {
                                        Text("حذف")
                                    }
                                }
                            }
                        }
                    }
                }
            }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("إغلاق") } }
    )
}

@Composable
private fun ShapePreviewCanvas(template: SavedShapeTemplate) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        drawCheckerboard(cellSize = 8f)
        val safeW = template.width.coerceAtLeast(0.1f)
        val safeL = template.length.coerceAtLeast(0.1f)
        val scale = min(size.width / safeW, size.height / safeL)
        val drawW = safeW * scale
        val drawH = safeL * scale
        val left = (size.width - drawW) / 2f
        val top = (size.height - drawH) / 2f
        drawPlanShape(
            left = left,
            top = top,
            w = drawW,
            h = drawH,
            appearance = template.appearance,
            shapeType = template.shapeType,
            rotationDeg = 0f,
            isSelected = false,
            vertices = template.vertices
        )
    }
}

@Composable
internal fun NumberField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth()
    )
}
