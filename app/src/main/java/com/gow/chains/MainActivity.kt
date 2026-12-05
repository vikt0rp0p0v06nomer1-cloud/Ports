package com.gow.chains

import android.app.Activity
import android.os.Bundle
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Color
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

class MainActivity : Activity() {
    private lateinit var stage: FrameLayout
    private lateinit var info: TextView
    private lateinit var controls: PspControls
    private var editing = false
    private var selectedGame: android.net.Uri? = null
    private lateinit var launchButton: Button
    private val pickFolder = 42

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE)
        stage = FrameLayout(this).apply { setBackgroundColor(Color.rgb(12, 14, 18)) }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(26, 18, 26, 18)
            setBackgroundColor(Color.argb(225, 20, 22, 28))
        }
        val title = TextView(this).apply {
            text = "GOD OF WAR\nCHAINS OF OLYMPUS"
            textSize = 25f; setTextColor(Color.rgb(226, 207, 166)); typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        }
        info = TextView(this).apply {
            text = "PSP EDITION  •  ANDROID\nВыберите папку, в которой находится игра."
            textSize = 14f; setTextColor(Color.LTGRAY); setPadding(0, 12, 0, 12)
        }
        val import = Button(this).apply { text = "ВЫБРАТЬ ПАПКУ С ИГРОЙ"; setOnClickListener { openFolderPicker() } }
        selectedGame = getSharedPreferences("game", MODE_PRIVATE).getString("uri", null)?.let { android.net.Uri.parse(it) }
        launchButton = Button(this).apply {
            text = "ЗАПУСТИТЬ GOD OF WAR"
            isEnabled = selectedGame != null
            setOnClickListener { launchGame() }
        }
        val edit = Button(this).apply { text = "РЕДАКТОР PSP-КНОПОК"; setOnClickListener {
            editing = !editing
            controls.editMode = editing
            controls.visibility = if (editing) View.VISIBLE else View.GONE
            text = if (editing) "ГОТОВО — СОХРАНИТЬ РАСКЛАДКУ" else "РЕДАКТОР PSP-КНОПОК"
            controls.invalidate()
        } }
        val note = TextView(this).apply {
            text = "Управление: левый аналог • крестовина • L/R • △ ○ × □ • START / SELECT\nПеретаскивайте кнопки в режиме редактора. Позиции сохраняются на устройстве."
            textSize = 12f; setTextColor(Color.GRAY); setPadding(0, 10, 0, 0)
        }
        panel.addView(title); panel.addView(info); panel.addView(import); panel.addView(launchButton); panel.addView(edit); panel.addView(note)
        stage.addView(panel, FrameLayout.LayoutParams((resources.displayMetrics.widthPixels * .42f).toInt(), FrameLayout.LayoutParams.MATCH_PARENT).apply { gravity = android.view.Gravity.CENTER })
        controls = PspControls()
        stage.addView(controls, FrameLayout.LayoutParams(-1, -1))
        controls.visibility = View.GONE
        setContentView(stage)
        playBundledIntro()
    }

    private fun playBundledIntro() {
        val video = VideoView(this)
        video.setBackgroundColor(Color.BLACK)
        stage.addView(video, FrameLayout.LayoutParams(-1, -1))
        try {
            val file = java.io.File(cacheDir, "intro.mp4")
            assets.open("intro.mp4").use { input -> file.outputStream().use { output -> input.copyTo(output) } }
            video.setVideoPath(file.absolutePath)
            video.setOnCompletionListener { stage.removeView(video) }
            video.setOnErrorListener { _, _, _ ->
                stage.removeView(video)
                Toast.makeText(this, "Не удалось воспроизвести встроенное вступление", Toast.LENGTH_LONG).show()
                true
            }
            video.setOnPreparedListener { mp -> mp.isLooping = false; video.start() }
        } catch (e: Exception) {
            stage.removeView(video)
            Toast.makeText(this, "Вступительное видео не найдено в ресурсах", Toast.LENGTH_LONG).show()
        }
    }

    private fun openFolderPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, pickFolder)
    }

    private fun findGameImage(folder: android.net.Uri): android.net.Uri? {
        val root = androidx.documentfile.provider.DocumentFile.fromTreeUri(this, folder) ?: return null
        val queue = java.util.ArrayDeque<Pair<androidx.documentfile.provider.DocumentFile, Int>>()
        queue.add(Pair(root, 0))
        var visited = 0
        val candidates = mutableListOf<androidx.documentfile.provider.DocumentFile>()
        while (queue.isNotEmpty() && visited < 3000) {
            val (dir, depth) = queue.removeFirst()
            if (!dir.isDirectory) continue
            for (child in dir.listFiles()) {
                visited++
                if (visited >= 3000) break
                if (child.isDirectory && depth < 5) queue.add(Pair(child, depth + 1))
                else if (child.isFile) {
                    val name = child.name?.lowercase() ?: continue
                    if (name.endsWith(".iso") || name.endsWith(".cso") || name.endsWith(".pbp")) candidates.add(child)
                }
            }
        }
        return candidates.sortedWith(compareBy<androidx.documentfile.provider.DocumentFile> {
            when (it.name?.substringAfterLast('.')?.lowercase()) {
                "iso" -> 0
                "cso" -> 1
                "pbp" -> 2
                else -> 3
            }
        }.thenBy { it.name ?: "" }).firstOrNull()?.uri
    }

    @Deprecated("Deprecated in Android API but supported for SAF result compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == pickFolder && resultCode == RESULT_OK) {
            val treeUri = data?.data ?: return
            val flags = data.flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            try {
                contentResolver.takePersistableUriPermission(treeUri, flags)
            } catch (_: SecurityException) {
                Toast.makeText(this, "Не удалось сохранить доступ к папке", Toast.LENGTH_LONG).show()
                return
            }
            info.text = "СКАНИРОВАНИЕ ПАПКИ ИГРЫ…"
            launchButton.isEnabled = false
            Thread {
                val gameUri = findGameImage(treeUri)
                runOnUiThread {
                    if (gameUri != null) {
                        selectedGame = gameUri
                        getSharedPreferences("game", MODE_PRIVATE).edit()
                            .putString("tree_uri", treeUri.toString())
                            .putString("uri", gameUri.toString()).apply()
                        val name = androidx.documentfile.provider.DocumentFile.fromSingleUri(this, gameUri)?.name ?: "Образ игры"
                        info.text = "ИГРА НАЙДЕНА: $name\nПапка сохранена. Можно запускать."
                        launchButton.isEnabled = true
                        Toast.makeText(this, "Папка сохранена, образ найден", Toast.LENGTH_SHORT).show()
                    } else {
                        info.text = "ОБРАЗ НЕ НАЙДЕН\nВ выбранной папке и подпапках нет ISO / CSO / PBP."
                        Toast.makeText(this, "Не найден ISO, CSO или PBP. Выбери папку с образом PSP.", Toast.LENGTH_LONG).show()
                    }
                }
            }.start()
        }
    }

    private fun launchGame() {
        val uri = selectedGame ?: run {
            Toast.makeText(this, "Сначала выберите папку с игрой", Toast.LENGTH_SHORT).show()
            return
        }
        // Start the PPSSPP Activity packaged in this APK. Never resolve an external ACTION_VIEW handler.
        val intent = Intent().apply {
            setClassName(packageName, "com.gow.chains.GameActivity")
            data = uri
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(this, "Не удалось запустить встроенный движок: " + e.message, Toast.LENGTH_LONG).show()
        }
    }

    inner class PspControls : View(this) {
        private val paint = Paint(3)
        var editMode = false
        private val labels = arrayOf("ANALOG","↑","↓","←","→","L","R","△","○","×","□","START","SELECT")
        private val defaults = arrayOf(floatArrayOf(.12f,.70f),floatArrayOf(.25f,.63f),floatArrayOf(.25f,.79f),floatArrayOf(.20f,.71f),floatArrayOf(.30f,.71f),floatArrayOf(.08f,.17f),floatArrayOf(.92f,.17f),floatArrayOf(.88f,.55f),floatArrayOf(.94f,.66f),floatArrayOf(.82f,.68f),floatArrayOf(.88f,.78f),floatArrayOf(.57f,.91f),floatArrayOf(.43f,.91f))
        private val pos = Array(13) { defaults[it].copyOf() }
        private val scale = FloatArray(13) { 1f }
        private var selected = -1
        private var dx = 0f
        private var dy = 0f
        private var gridEnabled = true
        private val density = resources.displayMetrics.density
        private val toolbarHeight get() = 54f * density
        private fun baseRadius(i: Int) = when {
            i == 0 -> 43f * density
            i in 1..4 -> 24f * density
            i in 5..10 -> 27f * density
            else -> 22f * density
        }
        private fun radius(i: Int) = baseRadius(i) * scale[i]

        init {
            val prefs = getSharedPreferences("psp_layout", MODE_PRIVATE)
            prefs.getString("positions", null)?.let { saved ->
                try {
                    val a = JSONArray(saved)
                    for (i in 0 until min(13, a.length())) {
                        val o = a.getJSONObject(i)
                        pos[i][0] = o.getDouble("x").toFloat().coerceIn(.03f, .97f)
                        pos[i][1] = o.getDouble("y").toFloat().coerceIn(.06f, .94f)
                        if (o.has("s")) scale[i] = o.getDouble("s").toFloat().coerceIn(.65f, 1.6f)
                    }
                } catch (_: Exception) {}
            }
        }

        private fun saveLayout() {
            val a = JSONArray()
            pos.indices.forEach { i ->
                a.put(JSONObject().put("x", pos[i][0]).put("y", pos[i][1]).put("s", scale[i]))
            }
            getSharedPreferences("psp_layout", MODE_PRIVATE).edit().putString("positions", a.toString()).apply()
        }

        private fun drawPill(c: Canvas, left: Float, top: Float, right: Float, bottom: Float, text: String, active: Boolean = false) {
            paint.style = Paint.Style.FILL
            paint.color = if (active) Color.rgb(135, 91, 37) else Color.argb(235, 32, 37, 47)
            c.drawRoundRect(left, top, right, bottom, 12f * density, 12f * density, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = density
            paint.color = if (active) Color.rgb(255, 218, 151) else Color.argb(220, 170, 178, 190)
            c.drawRoundRect(left, top, right, bottom, 12f * density, 12f * density, paint)
            paint.style = Paint.Style.FILL
            paint.color = Color.WHITE
            paint.textSize = 12f * density
            paint.typeface = Typeface.DEFAULT_BOLD
            paint.textAlign = Paint.Align.CENTER
            c.drawText(text, (left + right) / 2f, (top + bottom) / 2f + 4f * density, paint)
        }

        override fun onDraw(c: Canvas) {
            super.onDraw(c)
            val w = width.toFloat()
            val h = height.toFloat()
            if (editMode) {
                paint.color = Color.argb(95, 5, 8, 13)
                paint.style = Paint.Style.FILL
                c.drawRect(0f, 0f, w, h, paint)
                if (gridEnabled) {
                    paint.color = Color.argb(45, 220, 225, 235)
                    paint.strokeWidth = 1f
                    val step = 32f * density
                    var x = 0f
                    while (x < w) { c.drawLine(x, toolbarHeight, x, h, paint); x += step }
                    var y = toolbarHeight
                    while (y < h) { c.drawLine(0f, y, w, y, paint); y += step }
                }
                paint.color = Color.argb(235, 13, 17, 24)
                c.drawRect(0f, 0f, w, toolbarHeight, paint)
                val gap = 7f * density
                val bw = (w - gap * 5f) / 4f
                val bh = 38f * density
                val top = 8f * density
                drawPill(c, gap, top, gap + bw, top + bh, "− РАЗМЕР")
                drawPill(c, gap * 2 + bw, top, gap * 2 + bw * 2, top + bh, "+ РАЗМЕР")
                drawPill(c, gap * 3 + bw * 2, top, gap * 3 + bw * 3, top + bh, if (gridEnabled) "СЕТКА ✓" else "СЕТКА")
                drawPill(c, gap * 4 + bw * 3, top, w - gap, top + bh, "СБРОС")
            }

            for (i in labels.indices) {
                val x = pos[i][0] * w
                val y = pos[i][1] * h
                val r = radius(i)
                paint.color = if (editMode && i == selected) Color.argb(220, 176, 112, 37) else Color.argb(if (editMode) 175 else 135, 35, 40, 49)
                paint.style = Paint.Style.FILL
                c.drawCircle(x, y, r, paint)
                paint.color = if (editMode && i == selected) Color.WHITE else Color.argb(220, 235, 229, 215)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = if (i == selected) 3f * density else 2f * density
                c.drawCircle(x, y, r, paint)
                if (editMode && i == selected) {
                    paint.color = Color.argb(170, 255, 222, 155)
                    paint.strokeWidth = density
                    c.drawCircle(x, y, r + 7f * density, paint)
                }
                paint.style = Paint.Style.FILL
                paint.textAlign = Paint.Align.CENTER
                paint.textSize = (if (i == 0) 10f else 14f) * density
                paint.typeface = Typeface.DEFAULT_BOLD
                c.drawText(labels[i], x, y + 5f * density, paint)
            }
            if (editMode) {
                val status = if (selected >= 0) "Выбрано: ${labels[selected]}   •   Масштаб: ${(scale[selected] * 100).toInt()}%" else "Нажми кнопку, затем перетащи её"
                paint.color = Color.argb(220, 8, 11, 16)
                c.drawRect(0f, h - 34f * density, w, h, paint)
                paint.color = Color.WHITE
                paint.textSize = 12f * density
                paint.textAlign = Paint.Align.CENTER
                c.drawText(status, w / 2f, h - 12f * density, paint)
            }
        }

        private fun toolbarAction(x: Float, y: Float): Boolean {
            if (y > toolbarHeight) return false
            val gap = 7f * density
            val bw = (width - gap * 5f) / 4f
            val index = ((x - gap) / (bw + gap)).toInt()
            if (x < gap || index !in 0..3) return true
            when (index) {
                0 -> if (selected >= 0) scale[selected] = (scale[selected] - .1f).coerceAtLeast(.65f)
                1 -> if (selected >= 0) scale[selected] = (scale[selected] + .1f).coerceAtMost(1.6f)
                2 -> gridEnabled = !gridEnabled
                3 -> {
                    pos.indices.forEach { i -> pos[i][0] = defaults[i][0]; pos[i][1] = defaults[i][1]; scale[i] = 1f }
                    selected = -1
                    Toast.makeText(this@MainActivity, "Стандартная раскладка восстановлена", Toast.LENGTH_SHORT).show()
                }
            }
            saveLayout()
            invalidate()
            return true
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (!editMode) return false
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (toolbarAction(e.x, e.y)) return true
                    selected = pos.indices.minByOrNull { i ->
                        val x = pos[i][0] * width
                        val y = pos[i][1] * height
                        val ddx = x - e.x
                        val ddy = y - e.y
                        ddx * ddx + ddy * ddy
                    } ?: -1
                    if (selected >= 0) {
                        val sx = pos[selected][0] * width
                        val sy = pos[selected][1] * height
                        val dist = sqrt((sx - e.x) * (sx - e.x) + (sy - e.y) * (sy - e.y))
                        if (dist > radius(selected) + 18f * density) selected = -1
                    }
                    if (selected >= 0) {
                        dx = pos[selected][0] * width - e.x
                        dy = pos[selected][1] * height - e.y
                    }
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (selected >= 0) {
                        var nx = ((e.x + dx) / max(1, width)).coerceIn(.03f, .97f)
                        var ny = ((e.y + dy) / max(1, height)).coerceIn(.06f, .94f)
                        if (gridEnabled) {
                            val stepX = 16f * density / max(1f, width.toFloat())
                            val stepY = 16f * density / max(1f, height.toFloat())
                            nx = (kotlin.math.round(nx / stepX) * stepX).coerceIn(.03f, .97f)
                            ny = (kotlin.math.round(ny / stepY) * stepY).coerceIn(.06f, .94f)
                        }
                        val px = nx * width
                        val py = ny * height
                        val overlaps = pos.indices.any { i ->
                            if (i == selected) false else {
                                val ox = pos[i][0] * width
                                val oy = pos[i][1] * height
                                val minDist = radius(selected) + radius(i) + 5f * density
                                val ddx = px - ox
                                val ddy = py - oy
                                ddx * ddx + ddy * ddy < minDist * minDist
                            }
                        }
                        if (!overlaps) {
                            pos[selected][0] = nx
                            pos[selected][1] = ny
                        }
                        invalidate()
                    }
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    saveLayout()
                    invalidate()
                    return true
                }
            }
            return true
        }
    }
}
