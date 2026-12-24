package com.landplanner.lite

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

internal const val SHAPE_CIRCLE = "CIRCLE"
internal const val SHAPE_POLYGON = "POLYGON"

internal val RECT_NORMALIZED_VERTICES = listOf(
    0f to 0f,
    1f to 0f,
    1f to 1f,
    0f to 1f
)

private const val CIRCLE_SEGMENTS = 36

internal val CUSTOM_SHAPE_COLORS = listOf(
    0xFFD8B98DL,
    0xFFC7DCE5L,
    0xFFC8E0C8L,
    0xFFE8C4B4L,
    0xFFD9D2E9L,
    0xFFCFD8DCL,
    0xFFF3DFB5L,
    0xFFC4E4DFL
)

private val CATEGORY_PRESETS = listOf("Buildings", "Tents", "Outdoor", "Utilities", "Other")

internal fun circleNormalizedVertices(segments: Int = CIRCLE_SEGMENTS): List<Pair<Float, Float>> =
    List(segments) { i ->
        val angle = 2.0 * PI * i / segments
        (0.5f + 0.5f * cos(angle).toFloat()) to (0.5f + 0.5f * sin(angle).toFloat())
    }

internal fun resolveNormalizedVertices(
    shapeType: String,
    storedVertices: List<Pair<Float, Float>>
): List<Pair<Float, Float>> = when {
    isBlueDome(shapeType) -> BLUE_DOME_POLYGON
    storedVertices.size >= 3 -> storedVertices
    shapeType == SHAPE_CIRCLE -> circleNormalizedVertices()
    else -> RECT_NORMALIZED_VERTICES
}

internal fun verticesToJsonArray(vertices: List<Pair<Float, Float>>): JSONArray {
    val arr = JSONArray()
    vertices.forEach { (x, y) ->
        arr.put(JSONObject().apply {
            put("x", x.toDouble())
            put("y", y.toDouble())
        })
    }
    return arr
}

internal fun verticesFromJsonArray(arr: JSONArray?): List<Pair<Float, Float>> {
    if (arr == null) return emptyList()
    return buildList {
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val x = o.optDouble("x", Double.NaN)
            val y = o.optDouble("y", Double.NaN)
            if (!x.isNaN() && !y.isNaN()) {
                add(x.toFloat() to y.toFloat())
            }
        }
    }
}

internal data class NormalizedBoundsResult(
    val vertices: List<Pair<Float, Float>>,
    val width: Float,
    val length: Float
)

internal fun normalizeVertices(raw: List<Pair<Float, Float>>): NormalizedBoundsResult? {
    if (raw.size < 3) return null
    val minX = raw.minOf { it.first }
    val maxX = raw.maxOf { it.first }
    val minY = raw.minOf { it.second }
    val maxY = raw.maxOf { it.second }
    val w = maxX - minX
    val h = maxY - minY
    if (w < 1e-4f || h < 1e-4f) return null
    val norm = raw.map { (x, y) -> ((x - minX) / w) to ((y - minY) / h) }
    return NormalizedBoundsResult(norm, w, h)
}

internal fun polygonEdgeLengthsMeters(
    normVertices: List<Pair<Float, Float>>,
    widthMeters: Float,
    lengthMeters: Float
): List<Float> {
    if (normVertices.size < 2) return emptyList()
    return List(normVertices.size) { i ->
        val (x1, y1) = normVertices[i]
        val (x2, y2) = normVertices[(i + 1) % normVertices.size]
        hypot((x2 - x1) * widthMeters, (y2 - y1) * lengthMeters)
    }
}

internal fun polygonPerimeterMeters(
    normVertices: List<Pair<Float, Float>>,
    widthMeters: Float,
    lengthMeters: Float
): Float = polygonEdgeLengthsMeters(normVertices, widthMeters, lengthMeters).sum()

internal fun polygonAreaSquareMeters(
    normVertices: List<Pair<Float, Float>>,
    widthMeters: Float,
    lengthMeters: Float,
    shapeType: String = SHAPE_POLYGON
): Float {
    if (shapeType == SHAPE_CIRCLE && abs(widthMeters - lengthMeters) < 0.01f) {
        val r = (widthMeters + lengthMeters) / 4f
        return (PI * r * r).toFloat()
    }
    if (normVertices.size < 3) return 0f
    var sum = 0.0
    for (i in normVertices.indices) {
        val (x1, y1) = normVertices[i]
        val (x2, y2) = normVertices[(i + 1) % normVertices.size]
        sum += (x1 * widthMeters).toDouble() * (y2 * lengthMeters).toDouble() -
            (x2 * widthMeters).toDouble() * (y1 * lengthMeters).toDouble()
    }
    return abs(sum * 0.5).toFloat()
}

private fun orientation(a: Pair<Float, Float>, b: Pair<Float, Float>, c: Pair<Float, Float>): Float =
    (b.first - a.first) * (c.second - a.second) - (b.second - a.second) * (c.first - a.first)

private fun segmentsProperlyIntersect(
    a: Pair<Float, Float>,
    b: Pair<Float, Float>,
    c: Pair<Float, Float>,
    d: Pair<Float, Float>
): Boolean {
    val eps = 1e-5f
    val o1 = orientation(a, b, c)
    val o2 = orientation(a, b, d)
    val o3 = orientation(c, d, a)
    val o4 = orientation(c, d, b)
    return ((o1 > eps && o2 < -eps) || (o1 < -eps && o2 > eps)) &&
        ((o3 > eps && o4 < -eps) || (o3 < -eps && o4 > eps))
}

internal fun hasSelfIntersection(vertices: List<Pair<Float, Float>>, closed: Boolean = true): Boolean {
    val n = vertices.size
    if (n < 4) return false
    val edgeCount = if (closed) n else n - 1
    for (i in 0 until edgeCount) {
        val a = vertices[i]
        val b = vertices[(i + 1) % n]
        for (j in i + 1 until edgeCount) {
            val c = vertices[j]
            val d = vertices[(j + 1) % n]
            val sharesVertex = i == j ||
                (i + 1) % n == j ||
                i == (j + 1) % n ||
                (closed && (i + 1) % n == (j + 1) % n)
            if (!sharesVertex && segmentsProperlyIntersect(a, b, c, d)) {
                return true
            }
        }
    }
    return false
}

internal sealed class EdgeSolveResult {
    data class Success(
        val normalizedVertices: List<Pair<Float, Float>>,
        val widthMeters: Float,
        val lengthMeters: Float,
        val maxErrorMeters: Float
    ) : EdgeSolveResult()

    data class Conflict(val message: String) : EdgeSolveResult()
}

// Adjusts polygon vertices to match target edge lengths while keeping vertex order and approximate shape.
internal fun solvePolygonForEdgeLengths(
    currentNormVertices: List<Pair<Float, Float>>,
    currentWidth: Float,
    currentLength: Float,
    targetLengths: List<Float>
): EdgeSolveResult {
    val n = currentNormVertices.size
    if (n < 3 || targetLengths.size != n) {
        return EdgeSolveResult.Conflict("Polygon must have at least 3 edges with valid lengths.")
    }
    val invalidIndex = targetLengths.indexOfFirst { it <= 0.05f || it.isNaN() || it.isInfinite() }
    if (invalidIndex >= 0) {
        return EdgeSolveResult.Conflict("Edge ${invalidIndex + 1} must be greater than 0.05 m.")
    }
    val total = targetLengths.sum()
    val maxIdx = targetLengths.indices.maxByOrNull { targetLengths[it] } ?: 0
    val maxLen = targetLengths[maxIdx]
    val othersSum = total - maxLen
    if (maxLen >= othersSum - 1e-3f) {
        return EdgeSolveResult.Conflict(
            "Edge ${maxIdx + 1} (${formatMeters(maxLen)} m) is too long to close with the remaining edges (sum ${formatMeters(othersSum)} m)."
        )
    }

    val xs = FloatArray(n) { currentNormVertices[it].first * currentWidth }
    val ys = FloatArray(n) { currentNormVertices[it].second * currentLength }
    val origCx = xs.average().toFloat()
    val origCy = ys.average().toFloat()

    var maxErr = Float.POSITIVE_INFINITY
    val maxIterations = 500
    for (iter in 0 until maxIterations) {
        maxErr = 0f
        for (i in 0 until n) {
            val j = (i + 1) % n
            val dx = xs[j] - xs[i]
            val dy = ys[j] - ys[i]
            val dist = hypot(dx, dy)
            val target = targetLengths[i]
            val err = abs(dist - target)
            if (err > maxErr) maxErr = err
            if (dist > 1e-5f) {
                val factor = (dist - target) / (2f * dist)
                val ox = dx * factor
                val oy = dy * factor
                xs[i] += ox
                ys[i] += oy
                xs[j] -= ox
                ys[j] -= oy
            } else {
                val angle = 2.0 * PI * i / n
                xs[j] += (cos(angle) * target).toFloat()
                ys[j] += (sin(angle) * target).toFloat()
            }
        }
        // Keep centroid anchored so coordinates do not drift.
        val cx = xs.average().toFloat()
        val cy = ys.average().toFloat()
        val shiftX = origCx - cx
        val shiftY = origCy - cy
        for (i in 0 until n) {
            xs[i] += shiftX
            ys[i] += shiftY
        }
        if (maxErr < 0.002f) break
    }

    if (maxErr > 0.08f) {
        return EdgeSolveResult.Conflict(
            "These edge lengths could not converge to a closed polygon (error ${formatMeters(maxErr)} m). Adjust conflicting lengths."
        )
    }

    val solvedPoints = List(n) { xs[it] to ys[it] }
    if (hasSelfIntersection(solvedPoints, closed = true)) {
        return EdgeSolveResult.Conflict(
            "Applying those edge lengths causes overlapping/self-intersecting edges. Please adjust lengths or vertex positions."
        )
    }
    val norm = normalizeVertices(solvedPoints)
        ?: return EdgeSolveResult.Conflict("Resulting polygon collapsed to zero area. Please check edge lengths.")
    val area = polygonAreaSquareMeters(norm.vertices, norm.width, norm.length)
    if (area < 0.01f) {
        return EdgeSolveResult.Conflict("Resulting polygon area is too small. Please increase conflicting edges.")
    }
    return EdgeSolveResult.Success(
        normalizedVertices = norm.vertices,
        widthMeters = norm.width,
        lengthMeters = norm.length,
        maxErrorMeters = maxErr
    )
}

private enum class BuilderMode(val label: String) {
    RECT("Rectangle"),
    CIRCLE("Circle"),
    POLYGON("Polygon")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CustomShapeBuilderDialog(
    onDismiss: () -> Unit,
    onSaveTemplate: (SavedShapeTemplate) -> Unit
) {
    var mode by remember { mutableStateOf(BuilderMode.RECT) }

    // Rectangle state
    var rectWidthText by remember { mutableStateOf("3.00") }
    var rectLengthText by remember { mutableStateOf("5.00") }

    // Circle state
    var circleRadiusText by remember { mutableStateOf("2.00") }

    // Free polygon drawing state (canvas normalized coordinates 0..1 inside drawing board)
    val polyVertices = remember { mutableStateListOf<Pair<Float, Float>>() }
    val undoStack = remember { mutableStateListOf<List<Pair<Float, Float>>>() }
    val redoStack = remember { mutableStateListOf<List<Pair<Float, Float>>>() }
    var polyClosed by remember { mutableStateOf(false) }
    var draggingVertexIndex by remember { mutableIntStateOf(-1) }
    var drawError by remember { mutableStateOf("") }

    // Active editable polygon geometry (real-world normalized vertices + overall meters)
    var activeNormVertices by remember { mutableStateOf(RECT_NORMALIZED_VERTICES) }
    var activeWidth by remember { mutableFloatStateOf(3.00f) }
    var activeLength by remember { mutableFloatStateOf(5.00f) }
    var overallWidthText by remember { mutableStateOf("3.00") }
    var overallLengthText by remember { mutableStateOf("5.00") }
    val edgeLengthTexts = remember { mutableStateListOf<String>() }
    var dimError by remember { mutableStateOf("") }
    var dimStatus by remember { mutableStateOf("") }

    // Save metadata state
    var shapeName by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Buildings") }
    var appearance by remember {
        mutableStateOf(
            ShapeAppearance(
                fillColor = CUSTOM_SHAPE_COLORS[2],
                fillAlpha = 1.0f,
                borderEnabled = true,
                borderColor = DEFAULT_LEGACY_BORDER_COLOR,
                borderAlpha = 1.0f,
                borderThickness = BorderThicknessPreset.MEDIUM.px
            )
        )
    }
    var saveError by remember { mutableStateOf("") }

    fun pushUndoSnapshot() {
        undoStack.add(polyVertices.toList())
        redoStack.clear()
    }

    fun syncEdgeInputsFromActive() {
        edgeLengthTexts.clear()
        polygonEdgeLengthsMeters(activeNormVertices, activeWidth, activeLength).forEach { len ->
            edgeLengthTexts.add(formatMeters(len))
        }
    }

    fun applyRectMode() {
        val w = rectWidthText.parseDecimal()
        val l = rectLengthText.parseDecimal()
        if (w != null && l != null && w > 0.05f && l > 0.05f) {
            activeNormVertices = RECT_NORMALIZED_VERTICES
            activeWidth = w
            activeLength = l
            overallWidthText = formatMeters(w)
            overallLengthText = formatMeters(l)
            syncEdgeInputsFromActive()
            dimError = ""
        }
    }

    fun applyCircleMode() {
        val r = circleRadiusText.parseDecimal()
        if (r != null && r > 0.05f) {
            val d = r * 2f
            activeNormVertices = circleNormalizedVertices()
            activeWidth = d
            activeLength = d
            overallWidthText = formatMeters(d)
            overallLengthText = formatMeters(d)
            edgeLengthTexts.clear()
            dimError = ""
        }
    }

    fun finalizePolygonFromDrawing(boardScaleMeters: Float = 10f) {
        if (polyVertices.size < 3) {
            drawError = "Add at least 3 vertices to close the polygon."
            return
        }
        if (hasSelfIntersection(polyVertices, closed = true)) {
            drawError = "Edges intersect! Drag or undo vertices to remove crossing lines."
            return
        }
        val norm = normalizeVertices(polyVertices.toList())
        if (norm == null) {
            drawError = "Polygon needs non-zero width and length."
            return
        }
        val wM = (norm.width * boardScaleMeters).coerceAtLeast(0.5f)
        val lM = (norm.length * boardScaleMeters).coerceAtLeast(0.5f)
        activeNormVertices = norm.vertices
        activeWidth = wM
        activeLength = lM
        overallWidthText = formatMeters(wM)
        overallLengthText = formatMeters(lM)
        syncEdgeInputsFromActive()
        polyClosed = true
        drawError = ""
        dimError = ""
        dimStatus = "Polygon closed (${norm.vertices.size} vertices). Adjust overall size or edge lengths below."
    }

    LaunchedEffect(Unit) {
        syncEdgeInputsFromActive()
    }

    val currentShapeType = when (mode) {
        BuilderMode.RECT -> SHAPE_RECT
        BuilderMode.CIRCLE -> SHAPE_CIRCLE
        BuilderMode.POLYGON -> SHAPE_POLYGON
    }
    val hasValidGeometry = when (mode) {
        BuilderMode.RECT -> (rectWidthText.parseDecimal() ?: 0f) > 0.05f && (rectLengthText.parseDecimal() ?: 0f) > 0.05f
        BuilderMode.CIRCLE -> (circleRadiusText.parseDecimal() ?: 0f) > 0.05f
        BuilderMode.POLYGON -> polyClosed && activeNormVertices.size >= 3 && !hasSelfIntersection(activeNormVertices, true)
    }

    val previewPerimeter = if (hasValidGeometry) {
        if (mode == BuilderMode.CIRCLE) {
            (2.0 * PI * (activeWidth / 2f)).toFloat()
        } else {
            polygonPerimeterMeters(activeNormVertices, activeWidth, activeLength)
        }
    } else 0f
    val previewArea = if (hasValidGeometry) {
        polygonAreaSquareMeters(activeNormVertices, activeWidth, activeLength, currentShapeType)
    } else 0f

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.96f)
                .fillMaxHeight(0.94f),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Create New Shape", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        Text("إنشاء شكل مخصص بأبعاد حقيقية", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                    }
                    TextButton(onClick = onDismiss) { Text("إلغاء") }
                }
                HorizontalDivider()

                // Scrollable Body
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Mode Tabs
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        BuilderMode.entries.forEach { tab ->
                            val selected = mode == tab
                            val modifier = Modifier.weight(1f)
                            if (selected) {
                                Button(
                                    onClick = {},
                                    modifier = modifier,
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                                ) { Text(tab.label, fontSize = 12.sp) }
                            } else {
                                OutlinedButton(
                                    onClick = {
                                        mode = tab
                                        dimError = ""
                                        dimStatus = ""
                                        drawError = ""
                                        saveError = ""
                                        when (tab) {
                                            BuilderMode.RECT -> applyRectMode()
                                            BuilderMode.CIRCLE -> applyCircleMode()
                                            BuilderMode.POLYGON -> {
                                                if (polyClosed) {
                                                    val norm = normalizeVertices(polyVertices.toList())
                                                    if (norm != null) {
                                                        activeNormVertices = norm.vertices
                                                        overallWidthText = formatMeters(activeWidth)
                                                        overallLengthText = formatMeters(activeLength)
                                                        syncEdgeInputsFromActive()
                                                    }
                                                }
                                            }
                                        }
                                    },
                                    modifier = modifier,
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                                ) { Text(tab.label, fontSize = 12.sp) }
                            }
                        }
                    }

                    // Mode Inputs
                    when (mode) {
                        BuilderMode.RECT -> {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(Modifier.weight(1f)) {
                                    NumberField("Width (m)", rectWidthText) {
                                        rectWidthText = it
                                        applyRectMode()
                                    }
                                }
                                Box(Modifier.weight(1f)) {
                                    NumberField("Length (m)", rectLengthText) {
                                        rectLengthText = it
                                        applyRectMode()
                                    }
                                }
                            }
                        }

                        BuilderMode.CIRCLE -> {
                            NumberField("Radius (m)", circleRadiusText) {
                                circleRadiusText = it
                                applyCircleMode()
                            }
                            Text(
                                "Diameter: ${formatMeters(activeWidth)} m · Circumference: ${formatMeters(previewPerimeter)} m",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.DarkGray
                            )
                        }

                        BuilderMode.POLYGON -> {
                            Text(
                                if (polyClosed) {
                                    "Polygon closed. Drag vertices to reshape, or edit exact dimensions below."
                                } else {
                                    "Tap canvas to add vertices (drag any vertex to move). Tap Close Polygon when done."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.DarkGray
                            )
                            PolygonDrawingCanvas(
                                vertices = polyVertices,
                                closed = polyClosed,
                                appearance = appearance,
                                onAddVertex = { pt ->
                                    if (!polyClosed) {
                                        pushUndoSnapshot()
                                        polyVertices.add(pt)
                                        drawError = if (hasSelfIntersection(polyVertices, closed = false)) {
                                            "Warning: current edges intersect."
                                        } else ""
                                    }
                                },
                                onStartDragVertex = { idx ->
                                    draggingVertexIndex = idx
                                    pushUndoSnapshot()
                                },
                                onDragVertex = { idx, pt ->
                                    if (idx in polyVertices.indices) {
                                        polyVertices[idx] = pt
                                        if (polyClosed) {
                                            val norm = normalizeVertices(polyVertices.toList())
                                            if (norm != null && !hasSelfIntersection(polyVertices, true)) {
                                                activeNormVertices = norm.vertices
                                                activeWidth = (norm.width * 10f).coerceAtLeast(0.5f)
                                                activeLength = (norm.length * 10f).coerceAtLeast(0.5f)
                                                overallWidthText = formatMeters(activeWidth)
                                                overallLengthText = formatMeters(activeLength)
                                                syncEdgeInputsFromActive()
                                                drawError = ""
                                            } else {
                                                drawError = "Edges intersect! Adjust vertex position."
                                            }
                                        } else {
                                            drawError = if (hasSelfIntersection(polyVertices, false)) {
                                                "Warning: current edges intersect."
                                            } else ""
                                        }
                                    }
                                },
                                onEndDragVertex = { draggingVertexIndex = -1 },
                                draggingIndex = draggingVertexIndex
                            )
                            if (drawError.isNotBlank()) {
                                Text(drawError, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        if (undoStack.isNotEmpty()) {
                                            redoStack.add(polyVertices.toList())
                                            val prev = undoStack.removeAt(undoStack.lastIndex)
                                            polyVertices.clear()
                                            polyVertices.addAll(prev)
                                            if (polyVertices.size < 3) polyClosed = false
                                            drawError = ""
                                        }
                                    },
                                    enabled = undoStack.isNotEmpty()
                                ) { Text("Undo") }
                                OutlinedButton(
                                    onClick = {
                                        if (redoStack.isNotEmpty()) {
                                            undoStack.add(polyVertices.toList())
                                            val next = redoStack.removeAt(redoStack.lastIndex)
                                            polyVertices.clear()
                                            polyVertices.addAll(next)
                                            drawError = ""
                                        }
                                    },
                                    enabled = redoStack.isNotEmpty()
                                ) { Text("Redo") }
                                OutlinedButton(
                                    onClick = {
                                        if (polyVertices.isNotEmpty()) {
                                            pushUndoSnapshot()
                                            polyVertices.removeAt(polyVertices.lastIndex)
                                            if (polyVertices.size < 3) polyClosed = false
                                            drawError = ""
                                        }
                                    },
                                    enabled = polyVertices.isNotEmpty()
                                ) { Text("Delete Last") }
                                if (polyClosed) {
                                    OutlinedButton(onClick = {
                                        polyClosed = false
                                        drawError = ""
                                    }) { Text("Reopen") }
                                } else {
                                    Button(
                                        onClick = { finalizePolygonFromDrawing() },
                                        enabled = polyVertices.size >= 3
                                    ) { Text("Close Polygon") }
                                }
                                TextButton(
                                    onClick = {
                                        if (polyVertices.isNotEmpty()) pushUndoSnapshot()
                                        polyVertices.clear()
                                        polyClosed = false
                                        drawError = ""
                                        dimError = ""
                                        dimStatus = ""
                                    },
                                    enabled = polyVertices.isNotEmpty()
                                ) { Text("Clear") }
                            }
                        }
                    }

                    // Live Top-View Preview & Metrics
                    if (hasValidGeometry) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0xFFF8F9FA),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFE0E0E0))
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("Live Top-View Preview", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(170.dp)
                                        .background(Color.White, RoundedCornerShape(8.dp))
                                        .border(1.dp, Color(0xFFE5E5E5), RoundedCornerShape(8.dp))
                                        .padding(12.dp)
                                ) {
                                    BuilderPreviewCanvas(
                                        normVertices = activeNormVertices,
                                        widthMeters = activeWidth,
                                        lengthMeters = activeLength,
                                        appearance = appearance,
                                        showEdgeLabels = mode != BuilderMode.CIRCLE && activeNormVertices.size <= 12
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("Width: ${formatMeters(activeWidth)} m", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                                    Text("Length: ${formatMeters(activeLength)} m", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("Perimeter: ${formatMeters(previewPerimeter)} m", style = MaterialTheme.typography.bodySmall, color = Color.DarkGray)
                                    Text("Area: ${formatMeters(previewArea)} m²", style = MaterialTheme.typography.bodySmall, color = Color(0xFF1565C0), fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }

                    // Precise Dimension Editing for Closed Polygons
                    if (mode == BuilderMode.POLYGON && polyClosed && activeNormVertices.size >= 3) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0xFFFAFAFA),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFE0E0E0))
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("Precise Dimension Editing", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)

                                Text("Method 1: Overall Dimensions", style = MaterialTheme.typography.labelMedium, color = Color.DarkGray)
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(Modifier.weight(1f)) {
                                        NumberField("Overall W (m)", overallWidthText) { overallWidthText = it }
                                    }
                                    Box(Modifier.weight(1f)) {
                                        NumberField("Overall L (m)", overallLengthText) { overallLengthText = it }
                                    }
                                    Button(
                                        onClick = {
                                            val w = overallWidthText.parseDecimal()
                                            val l = overallLengthText.parseDecimal()
                                            if (w != null && l != null && w > 0.05f && l > 0.05f) {
                                                activeWidth = w
                                                activeLength = l
                                                syncEdgeInputsFromActive()
                                                dimError = ""
                                                dimStatus = "Scaled to ${formatMeters(w)} × ${formatMeters(l)} m."
                                            } else {
                                                dimError = "Enter valid positive width and length (> 0.05 m)."
                                            }
                                        },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                                    ) { Text("Apply") }
                                }

                                HorizontalDivider()

                                Text("Method 2: Individual Edge Lengths (m)", style = MaterialTheme.typography.labelMedium, color = Color.DarkGray)
                                edgeLengthTexts.forEachIndexed { idx, value ->
                                    NumberField("Edge ${idx + 1} (m)", value) { updated ->
                                        if (idx in edgeLengthTexts.indices) {
                                            edgeLengthTexts[idx] = updated
                                        }
                                    }
                                }
                                Button(
                                    onClick = {
                                        val parsed = edgeLengthTexts.map { it.parseDecimal() }
                                        if (parsed.any { it == null }) {
                                            dimError = "All edge lengths must be valid numbers."
                                            return@Button
                                        }
                                        when (
                                            val result = solvePolygonForEdgeLengths(
                                                currentNormVertices = activeNormVertices,
                                                currentWidth = activeWidth,
                                                currentLength = activeLength,
                                                targetLengths = parsed.filterNotNull()
                                            )
                                        ) {
                                            is EdgeSolveResult.Success -> {
                                                activeNormVertices = result.normalizedVertices
                                                activeWidth = result.widthMeters
                                                activeLength = result.lengthMeters
                                                overallWidthText = formatMeters(result.widthMeters)
                                                overallLengthText = formatMeters(result.lengthMeters)
                                                syncEdgeInputsFromActive()
                                                // Sync board preview vertices cleanly too
                                                polyVertices.clear()
                                                polyVertices.addAll(
                                                    result.normalizedVertices.map { (nx, ny) ->
                                                        (0.12f + nx * 0.76f) to (0.12f + ny * 0.76f)
                                                    }
                                                )
                                                dimError = ""
                                                dimStatus = "Geometry recalculated (max edge error ${formatMeters(result.maxErrorMeters)} m)."
                                            }

                                            is EdgeSolveResult.Conflict -> {
                                                dimError = result.message
                                                dimStatus = ""
                                            }
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text("Apply Edge Lengths") }

                                if (dimError.isNotBlank()) {
                                    Text(dimError, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                }
                                if (dimStatus.isNotBlank()) {
                                    Text(dimStatus, style = MaterialTheme.typography.bodySmall, color = Color(0xFF2E7D32))
                                }
                            }
                        }
                    }

                    // Save as Independent Template
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xFFFAFAFA),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFE0E0E0))
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("Save Shape Template", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            OutlinedTextField(
                                value = shapeName,
                                onValueChange = {
                                    shapeName = it
                                    saveError = ""
                                },
                                label = { Text("Shape Name (e.g. Outdoor Kitchen)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = category,
                                onValueChange = { category = it },
                                label = { Text("Category (optional)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                CATEGORY_PRESETS.forEach { preset ->
                                    FilterChip(
                                        selected = category.equals(preset, ignoreCase = true),
                                        onClick = { category = preset },
                                        label = { Text(preset, fontSize = 11.sp) }
                                    )
                                }
                            }
                            ShapeAppearancePanel(
                                appearance = appearance,
                                onAppearanceChange = { appearance = it },
                                shapeType = currentShapeType,
                                vertices = activeNormVertices,
                                widthMeters = activeWidth.coerceAtLeast(0.5f),
                                lengthMeters = activeLength.coerceAtLeast(0.5f),
                                showPreview = true
                            )
                            if (saveError.isNotBlank()) {
                                Text(saveError, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }

                HorizontalDivider()
                // Footer Action Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("Cancel") }
                    Button(
                        onClick = {
                            if (shapeName.isBlank()) {
                                saveError = "Please enter a shape name."
                                return@Button
                            }
                            if (!hasValidGeometry) {
                                saveError = if (mode == BuilderMode.POLYGON) {
                                    "Draw at least 3 vertices and tap Close Polygon first."
                                } else {
                                    "Please enter valid positive dimensions (> 0.05 m)."
                                }
                                return@Button
                            }
                            val now = System.currentTimeMillis()
                            val storedVerts = when (mode) {
                                BuilderMode.RECT -> RECT_NORMALIZED_VERTICES
                                BuilderMode.CIRCLE -> circleNormalizedVertices()
                                BuilderMode.POLYGON -> activeNormVertices.toList()
                            }
                            val finalAppearance = appearance.normalized()
                            val template = SavedShapeTemplate(
                                id = "custom_${now}_${(Math.random() * 9999).toInt()}",
                                name = shapeName.trim(),
                                width = activeWidth,
                                length = activeLength,
                                tentHeight = 0f,
                                color = finalAppearance.fillColor,
                                shapeType = currentShapeType,
                                isBuiltIn = false,
                                category = category.trim(),
                                vertices = storedVerts,
                                createdAt = now,
                                updatedAt = now,
                                appearance = finalAppearance
                            )
                            onSaveTemplate(template)
                        },
                        modifier = Modifier.weight(1.5f)
                    ) { Text("Save Shape") }
                }
            }
        }
    }
}

@Composable
private fun PolygonDrawingCanvas(
    vertices: List<Pair<Float, Float>>,
    closed: Boolean,
    appearance: ShapeAppearance,
    draggingIndex: Int,
    onAddVertex: (Pair<Float, Float>) -> Unit,
    onStartDragVertex: (Int) -> Unit,
    onDragVertex: (Int, Pair<Float, Float>) -> Unit,
    onEndDragVertex: () -> Unit
) {
    val textMeasurer = rememberTextMeasurer()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(220.dp)
            .background(Color.White, RoundedCornerShape(8.dp))
            .border(1.dp, Color(0xFFBDBDBD), RoundedCornerShape(8.dp))
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(closed) {
                    detectTapGestures { pos ->
                        if (!closed && size.width > 0 && size.height > 0) {
                            val nx = (pos.x / size.width).coerceIn(0.03f, 0.97f)
                            val ny = (pos.y / size.height).coerceIn(0.03f, 0.97f)
                            onAddVertex(nx to ny)
                        }
                    }
                }
                .pointerInput(Unit) {
                    var activeIdx = -1
                    detectDragGestures(
                        onDragStart = { pos ->
                            val hitRadius = 38f
                            activeIdx = vertices.indexOfFirst { (vx, vy) ->
                                hypot(vx * size.width - pos.x, vy * size.height - pos.y) <= hitRadius
                            }
                            if (activeIdx >= 0) {
                                onStartDragVertex(activeIdx)
                            }
                        },
                        onDrag = { change, _ ->
                            if (activeIdx >= 0 && size.width > 0 && size.height > 0) {
                                val nx = (change.position.x / size.width).coerceIn(0.03f, 0.97f)
                                val ny = (change.position.y / size.height).coerceIn(0.03f, 0.97f)
                                onDragVertex(activeIdx, nx to ny)
                                change.consume()
                            }
                        },
                        onDragEnd = {
                            if (activeIdx >= 0) onEndDragVertex()
                            activeIdx = -1
                        },
                        onDragCancel = {
                            if (activeIdx >= 0) onEndDragVertex()
                            activeIdx = -1
                        }
                    )
                }
        ) {
            // Subtle 1m grid (10x10 reference board)
            val cols = 10
            val rows = 10
            for (i in 1 until cols) {
                val x = size.width * i / cols
                drawLine(Color(0xFFEEEEEE), Offset(x, 0f), Offset(x, size.height), 1f)
            }
            for (j in 1 until rows) {
                val y = size.height * j / rows
                drawLine(Color(0xFFEEEEEE), Offset(0f, y), Offset(size.width, y), 1f)
            }

            if (vertices.isNotEmpty()) {
                val selfHit = hasSelfIntersection(vertices, closed = closed)
                val strokeColor = if (selfHit) Color(0xFFC62828) else Color(0xFF1565C0)
                val path = Path().apply {
                    vertices.forEachIndexed { idx, (vx, vy) ->
                        val p = Offset(vx * size.width, vy * size.height)
                        if (idx == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
                    }
                    if (closed && vertices.size >= 3) close()
                }
                if (closed && vertices.size >= 3) {
                    if (appearance.fillAlpha > 0f) {
                        drawPath(path, resolveFillColor(appearance))
                    }
                    if (!selfHit && appearance.borderEnabled && appearance.borderAlpha > 0f) {
                        drawPath(
                            path,
                            resolveBorderColor(appearance),
                            style = Stroke(
                                width = appearance.borderThickness.coerceIn(MIN_BORDER_THICKNESS_PX, MAX_BORDER_THICKNESS_PX),
                                join = StrokeJoin.Miter,
                                cap = StrokeCap.Square
                            )
                        )
                    } else if (selfHit) {
                        drawPath(
                            path,
                            strokeColor,
                            style = Stroke(width = 3f, join = StrokeJoin.Miter, cap = StrokeCap.Square)
                        )
                    }
                } else {
                    drawPath(
                        path,
                        strokeColor,
                        style = Stroke(width = 3f, join = StrokeJoin.Miter, cap = StrokeCap.Square)
                    )
                }

                // Numbered vertex handles
                vertices.forEachIndexed { idx, (vx, vy) ->
                    val center = Offset(vx * size.width, vy * size.height)
                    val isDragging = idx == draggingIndex
                    drawCircle(
                        color = if (isDragging) Color(0xFFE65100) else Color(0xFF1565C0),
                        radius = if (isDragging) 14f else 11f,
                        center = center
                    )
                    drawCircle(Color.White, radius = 8f, center = center)
                    val label = textMeasurer.measure(
                        text = "${idx + 1}",
                        style = TextStyle(color = Color(0xFF1565C0), fontSize = 8.sp, fontWeight = FontWeight.Bold)
                    )
                    drawText(
                        label,
                        topLeft = Offset(center.x - label.size.width / 2f, center.y - label.size.height / 2f)
                    )
                }
            }
        }
    }
}

@Composable
private fun BuilderPreviewCanvas(
    normVertices: List<Pair<Float, Float>>,
    widthMeters: Float,
    lengthMeters: Float,
    appearance: ShapeAppearance,
    showEdgeLabels: Boolean
) {
    val textMeasurer = rememberTextMeasurer()
    Canvas(modifier = Modifier.fillMaxSize()) {
        drawCheckerboard(cellSize = 10f)
        if (normVertices.size < 3 || widthMeters <= 0f || lengthMeters <= 0f) return@Canvas
        val pad = 18f
        val availW = max(size.width - pad * 2f, 10f)
        val availH = max(size.height - pad * 2f, 10f)
        val scale = min(availW / widthMeters, availH / lengthMeters)
        val drawW = widthMeters * scale
        val drawH = lengthMeters * scale
        val left = (size.width - drawW) / 2f
        val top = (size.height - drawH) / 2f

        val path = Path().apply {
            normVertices.forEachIndexed { idx, (nx, ny) ->
                val p = Offset(left + nx * drawW, top + ny * drawH)
                if (idx == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
            }
            close()
        }
        if (appearance.fillAlpha > 0f) {
            drawPath(path, resolveFillColor(appearance))
        }
        if (appearance.borderEnabled && appearance.borderAlpha > 0f) {
            drawPath(
                path,
                resolveBorderColor(appearance),
                style = Stroke(
                    width = appearance.borderThickness.coerceIn(MIN_BORDER_THICKNESS_PX, MAX_BORDER_THICKNESS_PX),
                    join = StrokeJoin.Miter,
                    cap = StrokeCap.Square
                )
            )
        }

        if (showEdgeLabels) {
            val edges = polygonEdgeLengthsMeters(normVertices, widthMeters, lengthMeters)
            normVertices.forEachIndexed { i, (x1, y1) ->
                val (x2, y2) = normVertices[(i + 1) % normVertices.size]
                val p1 = Offset(left + x1 * drawW, top + y1 * drawH)
                val p2 = Offset(left + x2 * drawW, top + y2 * drawH)
                drawCircle(Color(0xFF1565C0), radius = 3.5f, center = p1)
                val mid = Offset((p1.x + p2.x) / 2f, (p1.y + p2.y) / 2f)
                val tag = textMeasurer.measure(
                    text = "E${i + 1}:${formatMeters(edges[i])}",
                    style = TextStyle(color = Color(0xFF212121), fontSize = 8.sp, fontWeight = FontWeight.Medium)
                )
                val pillW = tag.size.width + 6f
                val pillH = tag.size.height + 2f
                val cx = mid.x.coerceIn(pillW / 2f, (size.width - pillW / 2f).coerceAtLeast(pillW / 2f))
                val cy = mid.y.coerceIn(pillH / 2f, (size.height - pillH / 2f).coerceAtLeast(pillH / 2f))
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.88f),
                    topLeft = Offset(cx - pillW / 2f, cy - pillH / 2f),
                    size = Size(pillW, pillH),
                    cornerRadius = CornerRadius(4f, 4f)
                )
                drawText(
                    tag,
                    topLeft = Offset(cx - tag.size.width / 2f, cy - tag.size.height / 2f)
                )
            }
        }
    }
}
