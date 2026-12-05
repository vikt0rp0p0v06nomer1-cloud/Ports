package com.gow.chains

import android.app.Activity
import android.os.Bundle
import android.content.Intent
import android.net.Uri
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Color
import android.view.MotionEvent
import android.view.View
import android.widget.*
import android.graphics.Typeface
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.min

class MainActivity : Activity() {
    private lateinit var stage: FrameLayout
    private lateinit var info: TextView
    private lateinit var controls: PspControls
    private var editing = false
    private val pick = 41
    private val pickIntro = 42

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
            text = "PSP EDITION  •  ANDROID\nВыберите собственный ISO / CSO / PBP файл."
            textSize = 14f; setTextColor(Color.LTGRAY); setPadding(0, 12, 0, 12)
        }
        val import = Button(this).apply { text = "ВЫБРАТЬ ОБРАЗ ИГРЫ"; setOnClickListener { openPicker() } }
        val intro = Button(this).apply { text = "ВЫБРАТЬ ВИДЕО-ПРЕВЬЮ"; setOnClickListener { openIntroPicker() } }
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
        panel.addView(title); panel.addView(info); panel.addView(import); panel.addView(intro); panel.addView(edit); panel.addView(note)
        stage.addView(panel, FrameLayout.LayoutParams((resources.displayMetrics.widthPixels * .42f).toInt(), FrameLayout.LayoutParams.MATCH_PARENT).apply { gravity = android.view.Gravity.CENTER })
        controls = PspControls()
        stage.addView(controls, FrameLayout.LayoutParams(-1, -1))
        controls.visibility = View.GONE
        setContentView(stage)
        getSharedPreferences("intro_video", MODE_PRIVATE).getString("uri", null)?.let { playIntro(Uri.parse(it)) }
    }

    private fun openIntroPicker() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "video/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(i, pickIntro)
    }

    private fun playIntro(uri: Uri) {
        val video = VideoView(this)
        video.setBackgroundColor(Color.BLACK)
        stage.addView(video, FrameLayout.LayoutParams(-1, -1))
        video.setVideoURI(uri)
        video.setOnCompletionListener { stage.removeView(video) }
        video.setOnErrorListener { _, _, _ ->
            stage.removeView(video)
            Toast.makeText(this, "Не удалось воспроизвести вступительное видео", Toast.LENGTH_LONG).show()
            true
        }
        video.setOnPreparedListener { mp -> mp.isLooping = false; video.start() }
        video.start()
    }

    private fun openPicker() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/octet-stream", "application/x-iso9660-image"))
        }
        startActivityForResult(i, pick)
    }
    @Deprecated("Deprecated in Android API but supported for SAF result compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == pickIntro && resultCode == RESULT_OK) {
            data?.data?.let { uri ->
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                getSharedPreferences("intro_video", MODE_PRIVATE).edit().putString("uri", uri.toString()).apply()
                Toast.makeText(this, "Видео сохранено — будет показываться при открытии приложения", Toast.LENGTH_LONG).show()
                playIntro(uri)
            }
        }
        if (requestCode == pick && resultCode == RESULT_OK) {
            data?.data?.let { uri ->
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                val name = uri.lastPathSegment?.substringAfterLast('/') ?: "Game image"
                info.text = "ОБРАЗ ВЫБРАН: $name\nФайл доступен приложению. Для запуска потребуется подключённое ядро PPSSPP."
                Toast.makeText(this, "Образ сохранён", Toast.LENGTH_SHORT).show()
            }
        }
    }

    inner class PspControls : View(this) {
        private val paint = Paint(3)
        var editMode = false
        private val labels = arrayOf("ANALOG","↑","↓","←","→","L","R","△","○","×","□","START","SELECT")
        private val defaults = arrayOf(floatArrayOf(.12f,.70f),floatArrayOf(.25f,.63f),floatArrayOf(.25f,.79f),floatArrayOf(.20f,.71f),floatArrayOf(.30f,.71f),floatArrayOf(.08f,.17f),floatArrayOf(.92f,.17f),floatArrayOf(.88f,.55f),floatArrayOf(.94f,.66f),floatArrayOf(.82f,.68f),floatArrayOf(.88f,.78f),floatArrayOf(.57f,.91f),floatArrayOf(.43f,.91f))
        private val pos = Array(13) { defaults[it].copyOf() }
        private var selected = -1
        private var dx = 0f; private var dy = 0f
        init {
            val saved = getSharedPreferences("psp_layout", MODE_PRIVATE).getString("positions", null)
            if (saved != null) try { val a=JSONArray(saved); for(i in 0 until min(13,a.length())) { val o=a.getJSONObject(i); pos[i][0]=o.getDouble("x").toFloat(); pos[i][1]=o.getDouble("y").toFloat() } } catch (_:Exception) {}
        }
        override fun onDraw(c: Canvas) {
            super.onDraw(c)
            val w=width.toFloat(); val h=height.toFloat()
            for(i in labels.indices) {
                val x=pos[i][0]*w; val y=pos[i][1]*h
                val r=if(i==0) 43f else if(i in 1..4) 24f else if(i in 5..10) 27f else 22f
                paint.color=if(editMode && i==selected) Color.argb(210,190,145,70) else Color.argb(135,35,40,49)
                paint.style=Paint.Style.FILL; c.drawCircle(x,y,r,paint)
                paint.color=if(editMode) Color.rgb(255,225,160) else Color.argb(220,235,229,215)
                paint.style=Paint.Style.STROKE; paint.strokeWidth=2.5f; c.drawCircle(x,y,r,paint)
                paint.style=Paint.Style.FILL; paint.textAlign=Paint.Align.CENTER; paint.textSize=if(i==0) 10f else 14f; paint.typeface=Typeface.DEFAULT_BOLD
                c.drawText(labels[i],x,y+5f,paint)
            }
            if(editMode) { paint.color=Color.WHITE; paint.textSize=16f; paint.textAlign=Paint.Align.CENTER; c.drawText("DRAG PSP BUTTONS • TAP DONE TO SAVE",w/2,32f,paint) }
        }
        override fun onTouchEvent(e: MotionEvent): Boolean {
            if(!editMode) return false
            when(e.action) {
                MotionEvent.ACTION_DOWN -> { selected=pos.indices.minByOrNull { val x=pos[it][0]*width; val y=pos[it][1]*height; (x-e.x)*(x-e.x)+(y-e.y)*(y-e.y) } ?: -1; dx=pos[selected][0]*width-e.x; dy=pos[selected][1]*height-e.y; invalidate(); return true }
                MotionEvent.ACTION_MOVE -> if(selected>=0) { pos[selected][0]=((e.x+dx)/max(1,width)).coerceIn(.03f,.97f); pos[selected][1]=((e.y+dy)/max(1,height)).coerceIn(.06f,.94f); invalidate(); return true }
                MotionEvent.ACTION_UP -> { val a=JSONArray(); pos.forEach { a.put(JSONObject().put("x",it[0]).put("y",it[1])) }; getSharedPreferences("psp_layout", MODE_PRIVATE).edit().putString("positions",a.toString()).apply(); selected=-1; return true }
            }
            return true
        }
    }
}
