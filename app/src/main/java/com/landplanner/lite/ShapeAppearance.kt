package com.landplanner.lite

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

internal const val DEFAULT_BLUE_FILL_COLOR = 0xFF64B5F6L
internal const val DEFAULT_BLUE_FILL_ALPHA = 0.35f
internal const val DEFAULT_BLUE_BORDER_COLOR = 0xFF0D47A1L
internal const val DEFAULT_BLUE_BORDER_ALPHA = 1.0f
internal const val DEFAULT_LEGACY_BORDER_COLOR = 0xFF6D6255L
internal const val DEFAULT_LEGACY_BORDER_THICKNESS = 2.0f

internal const val MIN_BORDER_THICKNESS_PX = 0.5f
internal const val MAX_BORDER_THICKNESS_PX = 12.0f

internal enum class BorderThicknessPreset(val label: String, val px: Float) {
    THIN("Thin", 1.5f),
    MEDIUM("Medium", 3.0f),
    THICK("Thick", 5.5f),
    CUSTOM("Custom", -1f)
}

internal fun presetForBorderThickness(px: Float): BorderThicknessPreset = when {
    abs(px - BorderThicknessPreset.THIN.px) <= 0.15f -> BorderThicknessPreset.THIN
    abs(px - BorderThicknessPreset.MEDIUM.px) <= 0.15f -> BorderThicknessPreset.MEDIUM
    abs(px - BorderThicknessPreset.THICK.px) <= 0.15f -> BorderThicknessPreset.THICK
    else -> BorderThicknessPreset.CUSTOM
}

internal data class ShapeAppearance(
    val fillColor: Long = 0xFFD8B98DL,
    val fillAlpha: Float = 1.0f,
    val borderEnabled: Boolean = true,
    val borderColor: Long = DEFAULT_LEGACY_BORDER_COLOR,
    val borderAlpha: Float = 1.0f,
    val borderThickness: Float = DEFAULT_LEGACY_BORDER_THICKNESS
) {
    fun normalized(): ShapeAppearance = copy(
        fillColor = ensureOpaqueRgb(fillColor),
        fillAlpha = fillAlpha.coerceIn(0f, 1f),
        borderColor = ensureOpaqueRgb(borderColor),
        borderAlpha = borderAlpha.coerceIn(0f, 1f),
        borderThickness = borderThickness.coerceIn(MIN_BORDER_THICKNESS_PX, MAX_BORDER_THICKNESS_PX)
    )
}

internal val APPEARANCE_COLOR_PRESETS = listOf(
    0xFF64B5F6L, // Light Blue
    0xFF0D47A1L, // Dark Blue
    0xFF1E88E5L, // Blue
    0xFF26C6DAL, // Cyan
    0xFF26A69AL, // Teal
    0xFF66BB6AL, // Green
    0xFFAED581L, // Light Green
    0xFFD8B98DL, // Sand
    0xFFFFB74DL, // Amber
    0xFFFF7043L, // Orange
    0xFFE53935L, // Red
    0xFFAB47BCL, // Purple
    0xFF6D6255L, // Warm Brown
    0xFF78909CL, // Blue Grey
    0xFF212121L, // Charcoal
    0xFFFFFFFFL  // White
)

internal fun ensureOpaqueRgb(colorLong: Long): Long =
    (colorLong and 0x00FFFFFFL) or 0xFF000000L

internal fun defaultBlueTentAppearance(): ShapeAppearance = ShapeAppearance(
    fillColor = DEFAULT_BLUE_FILL_COLOR,
    fillAlpha = DEFAULT_BLUE_FILL_ALPHA,
    borderEnabled = true,
    borderColor = DEFAULT_BLUE_BORDER_COLOR,
    borderAlpha = DEFAULT_BLUE_BORDER_ALPHA,
    borderThickness = BorderThicknessPreset.MEDIUM.px
)

internal fun defaultAppearanceFor(shapeType: String, legacyColor: Long): ShapeAppearance =
    if (isBlueDome(shapeType)) {
        defaultBlueTentAppearance()
    } else {
        ShapeAppearance(
            fillColor = ensureOpaqueRgb(legacyColor),
            fillAlpha = 1.0f,
            borderEnabled = true,
            borderColor = DEFAULT_LEGACY_BORDER_COLOR,
            borderAlpha = 1.0f,
            borderThickness = DEFAULT_LEGACY_BORDER_THICKNESS
        )
    }

internal fun resolveFillColor(appearance: ShapeAppearance): Color =
    Color(ensureOpaqueRgb(appearance.fillColor)).copy(alpha = appearance.fillAlpha.coerceIn(0f, 1f))

internal fun resolveBorderColor(appearance: ShapeAppearance): Color =
    Color(ensureOpaqueRgb(appearance.borderColor)).copy(alpha = appearance.borderAlpha.coerceIn(0f, 1f))

internal fun toHexRgb(colorLong: Long): String =
    String.format(Locale.US, "#%06X", colorLong and 0x00FFFFFFL)

internal fun parseHexColor(input: String): Long? {
    val clean = input.trim().removePrefix("#").uppercase(Locale.US)
    if (clean.length != 6) return null
    val rgb = clean.toLongOrNull(16) ?: return null
    return rgb or 0xFF000000L
}

internal fun formatPx(value: Float): String = String.format(Locale.US, "%.1f", value)

internal fun writeAppearanceToJson(obj: JSONObject, appearance: ShapeAppearance) {
    val n = appearance.normalized()
    obj.put("color", n.fillColor)
    obj.put("fillColor", n.fillColor)
    obj.put("fillAlpha", n.fillAlpha.toDouble())
    obj.put("borderEnabled", n.borderEnabled)
    obj.put("borderColor", n.borderColor)
    obj.put("borderAlpha", n.borderAlpha.toDouble())
    obj.put("borderThickness", n.borderThickness.toDouble())
}

internal fun readAppearanceFromJson(
    obj: JSONObject,
    shapeType: String,
    legacyColor: Long
): ShapeAppearance {
    val fallback = defaultAppearanceFor(shapeType, legacyColor)
    val hasAnyAppearanceField = obj.has("fillColor") ||
        obj.has("fillAlpha") ||
        obj.has("borderEnabled") ||
        obj.has("borderColor") ||
        obj.has("borderAlpha") ||
        obj.has("borderThickness")
    if (!hasAnyAppearanceField) return fallback
    return ShapeAppearance(
        fillColor = if (obj.has("fillColor")) obj.optLong("fillColor", fallback.fillColor) else fallback.fillColor,
        fillAlpha = obj.optDouble("fillAlpha", fallback.fillAlpha.toDouble()).toFloat(),
        borderEnabled = obj.optBoolean("borderEnabled", fallback.borderEnabled),
        borderColor = obj.optLong("borderColor", fallback.borderColor),
        borderAlpha = obj.optDouble("borderAlpha", fallback.borderAlpha.toDouble()).toFloat(),
        borderThickness = obj.optDouble("borderThickness", fallback.borderThickness.toDouble()).toFloat()
    ).normalized()
}

internal fun builtinAppearancesToJson(overrides: Map<String, ShapeAppearance>): String {
    val root = JSONObject()
    overrides.forEach { (id, app) ->
        val entry = JSONObject()
        writeAppearanceToJson(entry, app)
        root.put(id, entry)
    }
    return root.toString()
}

internal fun loadBuiltinAppearances(raw: String?): Map<String, ShapeAppearance> {
    if (raw.isNullOrBlank()) return emptyMap()
    return runCatching {
        val root = JSONObject(raw)
        val out = mutableMapOf<String, ShapeAppearance>()
        val keys = root.keys()
        while (keys.hasNext()) {
            val id = keys.next()
            val entry = root.optJSONObject(id) ?: continue
            val shapeType = if (id == "blue_standard") SHAPE_BLUE_STANDARD
            else if (id == "blue_winterization") SHAPE_BLUE_WINTER
            else SHAPE_RECT
            out[id] = readAppearanceFromJson(entry, shapeType, DEFAULT_BLUE_FILL_COLOR)
        }
        out
    }.getOrDefault(emptyMap())
}

private fun longColorToHsv(colorLong: Long): FloatArray {
    val argb = ensureOpaqueRgb(colorLong).toInt()
    val hsv = FloatArray(3)
    AndroidColor.colorToHSV(argb, hsv)
    return hsv
}

private fun hsvToLongColor(h: Float, s: Float, v: Float): Long {
    val argb = AndroidColor.HSVToColor(floatArrayOf(h.coerceIn(0f, 360f), s.coerceIn(0f, 1f), v.coerceIn(0f, 1f)))
    return (argb.toLong() and 0x00FFFFFFL) or 0xFF000000L
}

internal fun DrawScope.drawCheckerboard(
    left: Float = 0f,
    top: Float = 0f,
    width: Float = size.width,
    height: Float = size.height,
    cellSize: Float = 10f
) {
    val light = Color(0xFFFFFFFF)
    val dark = Color(0xFFE0E0E0)
    val cols = ceil(width / cellSize).toInt().coerceAtLeast(1)
    val rows = ceil(height / cellSize).toInt().coerceAtLeast(1)
    for (r in 0 until rows) {
        for (c in 0 until cols) {
            val x = left + c * cellSize
            val y = top + r * cellSize
            val w = min(cellSize, left + width - x)
            val h = min(cellSize, top + height - y)
            drawRect(
                color = if ((r + c) % 2 == 0) light else dark,
                topLeft = Offset(x, y),
                size = Size(w, h)
            )
        }
    }
}

@Composable
internal fun AppearanceColorPicker(
    label: String,
    selectedColor: Long,
    onColorSelected: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val normalizedColor = ensureOpaqueRgb(selectedColor)
    val initialHsv = remember(normalizedColor) { longColorToHsv(normalizedColor) }
    var hue by remember { mutableFloatStateOf(initialHsv[0]) }
    var sat by remember { mutableFloatStateOf(initialHsv[1]) }
    var value by remember { mutableFloatStateOf(initialHsv[2]) }
    var hexText by remember { mutableStateOf(toHexRgb(normalizedColor)) }
    var hexError by remember { mutableStateOf("") }
    var showVisualPicker by remember { mutableStateOf(false) }

    LaunchedEffect(normalizedColor) {
        val currentFromHsv = hsvToLongColor(hue, sat, value)
        if (currentFromHsv != normalizedColor) {
            val hsv = longColorToHsv(normalizedColor)
            hue = hsv[0]
            sat = hsv[1]
            value = hsv[2]
        }
        val expectedHex = toHexRgb(normalizedColor)
        if (parseHexColor(hexText) != normalizedColor) {
            hexText = expectedHex
            hexError = ""
        }
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color(normalizedColor))
                        .border(1.5.dp, Color(0xFF666666), CircleShape)
                )
                Column {
                    Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    Text(toHexRgb(normalizedColor), style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                }
            }
            TextButton(onClick = { showVisualPicker = !showVisualPicker }) {
                Text(if (showVisualPicker) "Hide Picker" else "Color Picker")
            }
        }

        // Preset color swatches
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            APPEARANCE_COLOR_PRESETS.forEach { preset ->
                val isChosen = normalizedColor == preset
                val hexLabel = toHexRgb(preset)
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable {
                            hexError = ""
                            onColorSelected(preset)
                        }
                        .semantics { contentDescription = "$label preset $hexLabel" },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(Color(preset))
                            .border(
                                width = if (isChosen) 3.dp else 1.dp,
                                color = if (isChosen) Color(0xFF1565C0) else Color(0xFF888888),
                                shape = CircleShape
                            )
                    )
                }
            }
        }

        // Expandable visual HSV color picker
        if (showVisualPicker) {
            val hueColor = remember(hue) { Color(hsvToLongColor(hue, 1f, 1f)) }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFFF4F6F8), RoundedCornerShape(8.dp))
                    .border(1.dp, Color(0xFFDADCE0), RoundedCornerShape(8.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // 2D Saturation / Value square
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(130.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .border(1.dp, Color(0xFFBDBDBD), RoundedCornerShape(6.dp))
                ) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                detectTapGestures { pos ->
                                    val s = (pos.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                    val v = (1f - pos.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                    sat = s
                                    value = v
                                    onColorSelected(hsvToLongColor(hue, s, v))
                                }
                            }
                            .pointerInput(Unit) {
                                detectDragGestures { change, _ ->
                                    val s = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                    val v = (1f - change.position.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                    sat = s
                                    value = v
                                    onColorSelected(hsvToLongColor(hue, s, v))
                                    change.consume()
                                }
                            }
                    ) {
                        drawRect(
                            brush = Brush.horizontalGradient(
                                colors = listOf(Color.White, hueColor)
                            )
                        )
                        drawRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(Color.Transparent, Color.Black)
                            )
                        )
                        val cx = sat * size.width
                        val cy = (1f - value) * size.height
                        drawCircle(Color.White, radius = 9f, center = Offset(cx, cy), style = Stroke(3f))
                        drawCircle(Color.Black, radius = 11f, center = Offset(cx, cy), style = Stroke(1.5f))
                    }
                }

                // Hue spectrum bar
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(28.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .border(1.dp, Color(0xFFBDBDBD), RoundedCornerShape(14.dp))
                ) {
                    val hueStops = remember {
                        listOf(
                            Color(hsvToLongColor(0f, 1f, 1f)),
                            Color(hsvToLongColor(60f, 1f, 1f)),
                            Color(hsvToLongColor(120f, 1f, 1f)),
                            Color(hsvToLongColor(180f, 1f, 1f)),
                            Color(hsvToLongColor(240f, 1f, 1f)),
                            Color(hsvToLongColor(300f, 1f, 1f)),
                            Color(hsvToLongColor(360f, 1f, 1f))
                        )
                    }
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                detectTapGestures { pos ->
                                    val h = (pos.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f) * 360f
                                    hue = h
                                    onColorSelected(hsvToLongColor(h, sat, value))
                                }
                            }
                            .pointerInput(Unit) {
                                detectDragGestures { change, _ ->
                                    val h = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f) * 360f
                                    hue = h
                                    onColorSelected(hsvToLongColor(h, sat, value))
                                    change.consume()
                                }
                            }
                    ) {
                        drawRect(brush = Brush.horizontalGradient(colors = hueStops))
                        val hx = (hue / 360f).coerceIn(0f, 1f) * size.width
                        drawLine(Color.White, Offset(hx, 0f), Offset(hx, size.height), strokeWidth = 4f)
                        drawLine(Color.Black, Offset(hx, 0f), Offset(hx, size.height), strokeWidth = 1.5f)
                    }
                }
            }
        }

        // Custom HEX input
        OutlinedTextField(
            value = hexText,
            onValueChange = { raw ->
                val filtered = raw.uppercase(Locale.US).filter { it in "0123456789ABCDEF#" }.take(7)
                hexText = filtered
                val parsed = parseHexColor(filtered)
                if (parsed != null) {
                    hexError = ""
                    onColorSelected(parsed)
                } else if (filtered.isNotBlank()) {
                    hexError = "Use #RRGGBB format (e.g. #64B5F6)"
                } else {
                    hexError = ""
                }
            },
            label = { Text("HEX Color (#RRGGBB)") },
            singleLine = true,
            isError = hexError.isNotBlank(),
            supportingText = if (hexError.isNotBlank()) {
                { Text(hexError) }
            } else null,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
internal fun AppearancePreviewCanvas(
    appearance: ShapeAppearance,
    shapeType: String,
    vertices: List<Pair<Float, Float>>,
    widthMeters: Float,
    lengthMeters: Float,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.fillMaxSize()) {
        drawCheckerboard(cellSize = 12f)
        val safeW = widthMeters.coerceAtLeast(0.1f)
        val safeL = lengthMeters.coerceAtLeast(0.1f)
        val pad = 16f
        val availW = (size.width - pad * 2f).coerceAtLeast(10f)
        val availH = (size.height - pad * 2f).coerceAtLeast(10f)
        val scale = min(availW / safeW, availH / safeL)
        val drawW = safeW * scale
        val drawH = safeL * scale
        val left = (size.width - drawW) / 2f
        val top = (size.height - drawH) / 2f

        val fill = resolveFillColor(appearance)
        val borderColor = resolveBorderColor(appearance)
        val borderStroke = Stroke(
            width = appearance.borderThickness.coerceIn(MIN_BORDER_THICKNESS_PX, MAX_BORDER_THICKNESS_PX),
            join = StrokeJoin.Miter,
            cap = StrokeCap.Square
        )

        val poly = when {
            isBlueDome(shapeType) -> BLUE_DOME_POLYGON
            shapeType == SHAPE_CIRCLE || shapeType == SHAPE_POLYGON || vertices.size >= 3 ->
                resolveNormalizedVertices(shapeType, vertices)
            else -> null
        }

        if (poly != null) {
            val outline = Path().apply {
                poly.forEachIndexed { idx, (nx, ny) ->
                    val p = Offset(left + nx * drawW, top + ny * drawH)
                    if (idx == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
                }
                close()
            }
            if (appearance.fillAlpha > 0f) {
                drawPath(outline, fill)
            }
            if (isBlueDome(shapeType)) {
                val ribColor = if (appearance.borderEnabled) borderColor.copy(alpha = (appearance.borderAlpha * 0.45f).coerceIn(0f, 1f))
                else Color(0xFF0D47A1).copy(alpha = 0.28f)
                drawLine(ribColor, Offset(left + drawW * 0.5f, top), Offset(left + drawW * 0.5f, top + drawH), 1.2f)
                drawLine(ribColor, Offset(left, top + drawH * 0.5f), Offset(left + drawW, top + drawH * 0.5f), 1.2f)
            }
            if (appearance.borderEnabled && appearance.borderAlpha > 0f) {
                drawPath(outline, borderColor, style = borderStroke)
            }
        } else {
            if (appearance.fillAlpha > 0f) {
                drawRect(fill, Offset(left, top), Size(drawW, drawH))
            }
            if (appearance.borderEnabled && appearance.borderAlpha > 0f) {
                drawRect(borderColor, Offset(left, top), Size(drawW, drawH), style = borderStroke)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ShapeAppearancePanel(
    appearance: ShapeAppearance,
    onAppearanceChange: (ShapeAppearance) -> Unit,
    shapeType: String = SHAPE_RECT,
    vertices: List<Pair<Float, Float>> = emptyList(),
    widthMeters: Float = 4f,
    lengthMeters: Float = 4f,
    showPreview: Boolean = true,
    onResetBlueDefault: (() -> Unit)? = null
) {
    val activePreset = presetForBorderThickness(appearance.borderThickness)
    val fillPercent = (appearance.fillAlpha * 100f).roundToInt().coerceIn(0, 100)
    val borderPercent = (appearance.borderAlpha * 100f).roundToInt().coerceIn(0, 100)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = Color(0xFFFAFAFA),
        border = BorderStroke(1.dp, Color(0xFFE0E0E0))
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        "Appearance / المظهر",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "Fill color, transparency & border",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.Gray
                    )
                }
                if (onResetBlueDefault != null) {
                    TextButton(onClick = onResetBlueDefault) {
                        Text("Default BLUE", fontSize = 11.sp)
                    }
                }
            }

            if (showPreview) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .border(1.dp, Color(0xFFBDBDBD), RoundedCornerShape(8.dp))
                ) {
                    AppearancePreviewCanvas(
                        appearance = appearance,
                        shapeType = shapeType,
                        vertices = vertices,
                        widthMeters = widthMeters,
                        lengthMeters = lengthMeters
                    )
                }
            }

            // A. Fill Color
            AppearanceColorPicker(
                label = "Fill Color / لون التعبئة",
                selectedColor = appearance.fillColor,
                onColorSelected = { color ->
                    onAppearanceChange(appearance.copy(fillColor = color))
                }
            )

            // B. Fill Transparency
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Fill Opacity / شفافية التعبئة", style = MaterialTheme.typography.labelMedium)
                    Text(
                        "$fillPercent%" + if (fillPercent == 0) " (Transparent)" else if (fillPercent == 100) " (Opaque)" else "",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF1565C0)
                    )
                }
                Slider(
                    value = appearance.fillAlpha.coerceIn(0f, 1f),
                    onValueChange = { alpha ->
                        onAppearanceChange(appearance.copy(fillAlpha = alpha.coerceIn(0f, 1f)))
                    },
                    valueRange = 0f..1f
                )
            }

            HorizontalDivider()

            // C. Border Settings
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        "Border / الحدود",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "Visible even when fill is 0%",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.Gray
                    )
                }
                Switch(
                    checked = appearance.borderEnabled,
                    onCheckedChange = { enabled ->
                        onAppearanceChange(appearance.copy(borderEnabled = enabled))
                    }
                )
            }

            if (appearance.borderEnabled) {
                AppearanceColorPicker(
                    label = "Border Color / لون الحدود",
                    selectedColor = appearance.borderColor,
                    onColorSelected = { color ->
                        onAppearanceChange(appearance.copy(borderColor = color))
                    }
                )

                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Border Opacity / شفافية الحدود", style = MaterialTheme.typography.labelMedium)
                        Text(
                            "$borderPercent%",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF1565C0)
                        )
                    }
                    Slider(
                        value = appearance.borderAlpha.coerceIn(0f, 1f),
                        onValueChange = { alpha ->
                            onAppearanceChange(appearance.copy(borderAlpha = alpha.coerceIn(0f, 1f)))
                        },
                        valueRange = 0f..1f
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Border Thickness / سماكة الحدود", style = MaterialTheme.typography.labelMedium)
                        Text(
                            "${formatPx(appearance.borderThickness)} px (${activePreset.label})",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF1565C0)
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        BorderThicknessPreset.entries.forEach { preset ->
                            FilterChip(
                                selected = activePreset == preset,
                                onClick = {
                                    if (preset != BorderThicknessPreset.CUSTOM) {
                                        onAppearanceChange(appearance.copy(borderThickness = preset.px))
                                    }
                                },
                                label = { Text(preset.label, fontSize = 11.sp) }
                            )
                        }
                    }
                    Slider(
                        value = appearance.borderThickness.coerceIn(MIN_BORDER_THICKNESS_PX, MAX_BORDER_THICKNESS_PX),
                        onValueChange = { px ->
                            onAppearanceChange(appearance.copy(borderThickness = px))
                        },
                        valueRange = MIN_BORDER_THICKNESS_PX..MAX_BORDER_THICKNESS_PX
                    )
                }
            }
        }
    }
}

@Composable
internal fun ShapeAppearanceDialog(
    title: String,
    subtitle: String,
    initialAppearance: ShapeAppearance,
    shapeType: String,
    vertices: List<Pair<Float, Float>>,
    widthMeters: Float,
    lengthMeters: Float,
    saveToTemplateLabel: String? = null,
    saveToTemplateConfirmMessage: String? = null,
    onDismiss: () -> Unit,
    onApply: (ShapeAppearance) -> Unit,
    onSaveToTemplate: ((ShapeAppearance) -> Unit)? = null
) {
    var draft by remember(initialAppearance) { mutableStateOf(initialAppearance.normalized()) }
    var showConfirmTemplateOverwrite by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.90f),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                    }
                    TextButton(onClick = onDismiss) { Text("إلغاء") }
                }
                HorizontalDivider()

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ShapeAppearancePanel(
                        appearance = draft,
                        onAppearanceChange = { draft = it },
                        shapeType = shapeType,
                        vertices = vertices,
                        widthMeters = widthMeters,
                        lengthMeters = lengthMeters,
                        showPreview = true,
                        onResetBlueDefault = if (isBlueDome(shapeType)) {
                            { draft = defaultBlueTentAppearance() }
                        } else null
                    )

                    if (onSaveToTemplate != null && !saveToTemplateLabel.isNullOrBlank()) {
                        OutlinedButton(
                            onClick = { showConfirmTemplateOverwrite = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(saveToTemplateLabel)
                        }
                    }
                }

                HorizontalDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                        Text("Cancel / إلغاء")
                    }
                    Button(
                        onClick = { onApply(draft.normalized()) },
                        modifier = Modifier.weight(1.3f)
                    ) {
                        Text("Apply / تطبيق")
                    }
                }
            }
        }
    }

    if (showConfirmTemplateOverwrite && onSaveToTemplate != null) {
        AlertDialog(
            onDismissRequest = { showConfirmTemplateOverwrite = false },
            title = { Text("Update Template Appearance?") },
            text = {
                Text(
                    saveToTemplateConfirmMessage
                        ?: "Update the saved template's default appearance for future placements? Existing placed objects will stay independent."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showConfirmTemplateOverwrite = false
                        onSaveToTemplate(draft.normalized())
                    }
                ) { Text("Update Template") }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmTemplateOverwrite = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}
