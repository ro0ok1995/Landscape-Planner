package com.landplanner.lite

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.min

private data class PlanItem(
    val id: Long,
    val name: String,
    val width: Float,
    val height: Float,
    val x: Float,
    val y: Float,
    val color: Long = 0xFFD8B98D,
    val shapeType: String = "RECT"
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { PlannerScreen() } }
    }
}

@Composable
private fun PlannerScreen() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { context.getSharedPreferences("land_planner", 0) }
    var landW by remember { mutableFloatStateOf(prefs.getFloat("landW", 10f)) }
    var landH by remember { mutableFloatStateOf(prefs.getFloat("landH", 15f)) }
    val items = remember { mutableStateListOf<PlanItem>() }
    var selectedId by remember { mutableStateOf<Long?>(null) }
    var dialog by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var itemW by remember { mutableStateOf("2") }
    var itemH by remember { mutableStateOf("2") }
    var editLandW by remember { mutableStateOf(landW.toString()) }
    var editLandH by remember { mutableStateOf(landH.toString()) }
    var status by remember { mutableStateOf("جاهز") }
    var showTemplates by remember { mutableStateOf(false) }

    fun savePlan() {
        val arr = JSONArray()
        items.forEach { p ->
            arr.put(JSONObject().apply {
                put("id", p.id); put("name", p.name); put("width", p.width); put("height", p.height)
                put("x", p.x); put("y", p.y); put("color", p.color); put("shapeType", p.shapeType)
            })
        }
        prefs.edit().putFloat("landW", landW).putFloat("landH", landH)
            .putString("items", arr.toString()).apply()
        status = "تم حفظ التصميم"
    }

    LaunchedEffect(Unit) {
        val raw = prefs.getString("items", null)
        if (raw != null) runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                items.add(PlanItem(o.getLong("id"), o.getString("name"), o.getDouble("width").toFloat(),
                    o.getDouble("height").toFloat(), o.getDouble("x").toFloat(), o.getDouble("y").toFloat(),
                    o.optLong("color", 0xFFD8B98D), o.optString("shapeType", "RECT")))
            }
        }
    }

    val selected = items.firstOrNull { it.id == selectedId }

    Column(Modifier.fillMaxSize().background(Color(0xFFF5F5F5)).padding(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("مخطط الأرض", style = MaterialTheme.typography.headlineSmall)
                Text("Land Planner Lite · 2D", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
            }
            Button(onClick = { savePlan() }) { Text("حفظ") }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { editLandW = landW.toString(); editLandH = landH.toString(); dialog = "land" }) { Text("أبعاد الأرض") }
            Button(onClick = { name = ""; itemW = "2"; itemH = "2"; dialog = "add" }) { Text("+ إضافة عنصر") }
            OutlinedButton(onClick = { showTemplates = true }) { Text("قوالب BLUE") }
        }
        Spacer(Modifier.height(8.dp))
        Text("الأرض: ${landW} × ${landH} متر  |  المساحة: ${"%.2f".format(landW * landH)} م²")
        Spacer(Modifier.height(6.dp))
        Text("اسحب العناصر بإصبعك. اضغط على عنصر لتحديده.", style = MaterialTheme.typography.bodySmall, color = Color.DarkGray)
        Box(Modifier.weight(1f).fillMaxWidth().background(Color.White)) {
            Canvas(Modifier.fillMaxSize()
                .pointerInput(landW, landH, items.toList()) {
                    androidx.compose.foundation.gestures.detectTapGestures { pos ->
                        val scale = min(size.width / landW, size.height / landH)
                        val ox = (size.width - landW * scale) / 2f
                        val oy = (size.height - landH * scale) / 2f
                        selectedId = items.asReversed().firstOrNull { p ->
                            val l = ox + p.x * scale
                            val t = oy + p.y * scale
                            pos.x in l..(l + p.width * scale) && pos.y in t..(t + p.height * scale)
                        }?.id
                    }
                }
                .pointerInput(landW, landH, items.toList()) {
                detectDragGestures(
                    onDragStart = { pos ->
                        val scale = min(size.width / landW, size.height / landH)
                        val ox = (size.width - landW * scale) / 2f
                        val oy = (size.height - landH * scale) / 2f
                        selectedId = items.asReversed().firstOrNull { p ->
                            val l = ox + p.x * scale
                            val t = oy + p.y * scale
                            pos.x in l..(l + p.width * scale) && pos.y in t..(t + p.height * scale)
                        }?.id
                    },
                    onDrag = { change, drag ->
                        val id = selectedId
                        val scale = min(size.width / landW, size.height / landH)
                        val ox = (size.width - landW * scale) / 2f
                        val oy = (size.height - landH * scale) / 2f
                        if (id != null && scale > 0) {
                            val index = items.indexOfFirst { it.id == id }
                            if (index >= 0) {
                                val p = items[index]
                                val nx = (p.x + drag.x / scale).coerceIn(0f, (landW - p.width).coerceAtLeast(0f))
                                val ny = (p.y + drag.y / scale).coerceIn(0f, (landH - p.height).coerceAtLeast(0f))
                                items[index] = p.copy(x = nx, y = ny)
                            }
                        }
                        change.consume()
                    }
                )
            }) {
                val scale = min(size.width / landW, size.height / landH)
                val plotW = landW * scale
                val plotH = landH * scale
                val ox = (size.width - plotW) / 2f
                val oy = (size.height - plotH) / 2f
                // subtle one-metre grid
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
                    val left = ox + p.x * scale
                    val top = oy + p.y * scale
                    val w = p.width * scale
                    val h = p.height * scale
                    val c = Color(p.color)
                    val outline = if (p.shapeType == "BLUE" || p.shapeType == "BLUE_WINTER") {
                        Path().apply {
                            val pts = listOf(0.18f to 0f, 0.82f to 0f, 1f to 0.22f, 1f to 0.78f,
                                0.82f to 1f, 0.18f to 1f, 0f to 0.78f, 0f to 0.22f)
                            pts.forEachIndexed { index, pt ->
                                val point = Offset(left + pt.first * w, top + pt.second * h)
                                if (index == 0) moveTo(point.x, point.y) else lineTo(point.x, point.y)
                            }
                            close()
                        }
                    } else null
                    if (outline != null) {
                        drawPath(outline, c)
                        drawPath(outline, if (p.id == selectedId) Color(0xFF1565C0) else Color(0xFF6D6255),
                            style = Stroke(if (p.id == selectedId) 4f else 2f))
                        drawLine(Color(0xFF6D6255), Offset(left + w * .5f, top), Offset(left + w * .5f, top + h), 1.5f)
                        drawLine(Color(0xFF6D6255), Offset(left, top + h * .5f), Offset(left + w, top + h * .5f), 1.5f)
                    } else {
                        drawRect(c, Offset(left, top), Size(w, h))
                        drawRect(if (p.id == selectedId) Color(0xFF1565C0) else Color(0xFF6D6255),
                            Offset(left, top), Size(w, h), style = Stroke(if (p.id == selectedId) 4f else 2f))
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        if (selected != null) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(10.dp)) {
                    Text("العنصر المحدد: ${selected.name}", style = MaterialTheme.typography.titleMedium)
                    Text("${selected.width} × ${selected.height} م  |  الموقع: ${"%.2f".format(selected.x)}, ${"%.2f".format(selected.y)}")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            name = selected.name; itemW = selected.width.toString(); itemH = selected.height.toString(); dialog = "edit"
                        }) { Text("تعديل") }
                        OutlinedButton(onClick = {
                            items.removeAll { it.id == selected.id }; selectedId = null; status = "تم حذف العنصر"
                        }) { Text("حذف") }
                        OutlinedButton(onClick = {
                            items.add(selected.copy(id = System.currentTimeMillis(), x = (selected.x + 0.3f).coerceAtMost((landW-selected.width).coerceAtLeast(0f)), y = (selected.y + 0.3f).coerceAtMost((landH-selected.height).coerceAtLeast(0f))))
                            status = "تم نسخ العنصر"
                        }) { Text("نسخ") }
                    }
                }
            }
        } else {
            Text("لم يتم تحديد عنصر", color = Color.Gray)
        }
        Spacer(Modifier.height(4.dp))
        Text(status, style = MaterialTheme.typography.bodySmall, color = Color(0xFF47734B))
    }

    if (showTemplates) AlertDialog(
        onDismissRequest = { showTemplates = false },
        title = { Text("قوالب خيام BLUE") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("اختر القالب لإضافته إلى الأرض. يمكنك تعديل أبعاده بعد إضافته.")
            Button(onClick = {
                val w = 4.35f; val h = 5.70f
                if (w <= landW && h <= landH) {
                    val p = PlanItem(System.currentTimeMillis(), "BLUE - Standard", w, h, 0f, 0f, 0xFFD8B98D, "BLUE")
                    items.add(p); selectedId = p.id
                } else status = "أبعاد الأرض أصغر من القالب؛ كبّر الأرض أولاً"
                showTemplates = false
            }, modifier = Modifier.fillMaxWidth()) { Text("BLUE Standard · 5.70 × 4.35 م") }
            Button(onClick = {
                val w = 5.70f; val h = 7.55f
                if (w <= landW && h <= landH) {
                    val p = PlanItem(System.currentTimeMillis(), "BLUE - Winterization", w, h, 0f, 0f, 0xFFC7DCE5, "BLUE_WINTER")
                    items.add(p); selectedId = p.id
                } else status = "أبعاد الأرض أصغر من القالب؛ كبّر الأرض أولاً"
                showTemplates = false
            }, modifier = Modifier.fillMaxWidth()) { Text("BLUE Winterization · 7.55 × 5.70 م") }
        } },
        confirmButton = { TextButton(onClick = { showTemplates = false }) { Text("إغلاق") } }
    )

    if (dialog == "land") AlertDialog(
        onDismissRequest = { dialog = "" },
        title = { Text("أبعاد الأرض بالمتر") },
        text = { Column {
            NumberField("العرض", editLandW) { editLandW = it }
            NumberField("الطول", editLandH) { editLandH = it }
        } },
        confirmButton = { TextButton(onClick = {
            val w = editLandW.toFloatOrNull(); val h = editLandH.toFloatOrNull()
            if (w != null && h != null && w > 0 && h > 0) {
                landW = w; landH = h
                items.indices.forEach { i ->
                    val p = items[i]
                    items[i] = p.copy(x = p.x.coerceIn(0f, (w-p.width).coerceAtLeast(0f)), y = p.y.coerceIn(0f, (h-p.height).coerceAtLeast(0f)))
                }
                dialog = ""
            }
        }) { Text("اعتماد") } },
        dismissButton = { TextButton(onClick = { dialog = "" }) { Text("إلغاء") } }
    )

    if (dialog == "add" || dialog == "edit") {
        val editing = dialog == "edit"
        AlertDialog(
            onDismissRequest = { dialog = "" },
            title = { Text(if (editing) "تعديل العنصر" else "إضافة عنصر") },
            text = { Column {
                OutlinedTextField(name, { name = it }, label = { Text("اسم العنصر") }, singleLine = true)
                NumberField("العرض بالمتر", itemW) { itemW = it }
                NumberField("الطول بالمتر", itemH) { itemH = it }
            } },
            confirmButton = { TextButton(onClick = {
                val w = itemW.toFloatOrNull(); val h = itemH.toFloatOrNull()
                if (name.isNotBlank() && w != null && h != null && w > 0 && h > 0 && w <= landW && h <= landH) {
                    if (editing) {
                        val index = items.indexOfFirst { it.id == selectedId }
                        if (index >= 0) {
                            val p = items[index]
                            items[index] = p.copy(name = name, width = w, height = h,
                                x = p.x.coerceIn(0f, (landW-w).coerceAtLeast(0f)), y = p.y.coerceIn(0f, (landH-h).coerceAtLeast(0f)))
                        }
                    } else {
                        val p = PlanItem(System.currentTimeMillis(), name, w, h, 0f, 0f)
                        items.add(p); selectedId = p.id
                    }
                    dialog = ""
                }
            }) { Text("اعتماد") } },
            dismissButton = { TextButton(onClick = { dialog = "" }) { Text("إلغاء") } }
        )
    }
}

@Composable
private fun NumberField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(value, onChange, label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
}
