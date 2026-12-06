package com.gow.chains

import android.app.Activity
import android.os.Bundle
import android.content.Intent
import android.net.Uri
import android.view.View
import android.widget.FrameLayout
import android.widget.VideoView
import android.media.MediaPlayer
import android.widget.Toast
import android.os.Handler
import android.os.Looper
import androidx.documentfile.provider.DocumentFile

class MainActivity : Activity() {
    private val pickFolder = 42
    private var selectedGame: Uri? = null
    private var launchStarted = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        window.decorView.systemUiVisibility =
            (View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
             View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE)

        if (org.ppsspp.ppsspp.BuildConfig.IS_DUO) { showCollectionLauncher(); return }
        selectedGame = getSharedPreferences("game", MODE_PRIVATE)
            .getString("uri", null)?.let { Uri.parse(it) }

        // The bundled intro is shared by both launcher editions.
        val introPrefs = if (org.ppsspp.ppsspp.BuildConfig.IS_DUO) "gow_audio_video_" + collectionGame else "gow_audio_video"
        val introEnabled = getSharedPreferences(introPrefs, MODE_PRIVATE)
            .getBoolean("introEnabled", !org.ppsspp.ppsspp.BuildConfig.IS_COD)
        if (!introEnabled) {
            if (selectedGame != null) launchGame() else openFolderPicker()
        } else {
            playIntroThenContinue()
        }
    }

    // Universal intro playback powered by AndroidX Media3/ExoPlayer.
    // TextureView rendering + decoder fallback + aspect-aware scaling avoid the
    // black SurfaceView/VideoView output seen on some Android device decoders.
    private fun playIntroThenContinue() {
        val introFile = java.io.File(cacheDir, "psp_intro.mp4")
        try {
            assets.open("intro.mp4").use { input ->
                java.io.FileOutputStream(introFile).use { output -> input.copyTo(output) }
            }
            if (!introFile.isFile || introFile.length() < 1024L) {
                continueAfterIntro()
                return
            }
        } catch (_: Exception) {
            continueAfterIntro()
            return
        }

        // Use a plain TextureView as ExoPlayer's output surface. PlayerView does
        // not expose a public TextureView setter in this Media3 version.
        val textureView = android.view.TextureView(this)
        val root = FrameLayout(this).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            addView(textureView, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ))
        }
        setContentView(root)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        var continued = false
        var prepared = false
        val handler = Handler(Looper.getMainLooper())
        val exoPlayer = try {
            androidx.media3.exoplayer.ExoPlayer.Builder(this)
                .setSeekBackIncrementMs(5000L)
                .setSeekForwardIncrementMs(5000L)
                .build()
        } catch (_: Exception) {
            window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            continueAfterIntro()
            return
        }
        exoPlayer.setVideoTextureView(textureView)

        fun finishIntro() {
            if (continued || isFinishing || isDestroyed) return
            continued = true
            handler.removeCallbacksAndMessages(null)
            try {
                exoPlayer.clearVideoTextureView(textureView)
                exoPlayer.release()
            } catch (_: Exception) {}
            window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            continueAfterIntro()
        }

        // Do not hang the launcher if a device decoder cannot initialize the stream.
        handler.postDelayed({ finishIntro() }, 45000L)
        exoPlayer.addListener(object : androidx.media3.common.Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == androidx.media3.common.Player.STATE_READY) prepared = true
                if (playbackState == androidx.media3.common.Player.STATE_ENDED) finishIntro()
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                finishIntro()
            }
        })
        try {
            exoPlayer.setMediaItem(
                androidx.media3.common.MediaItem.fromUri(Uri.fromFile(introFile))
            )
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
        } catch (_: Exception) {
            finishIntro()
        }
    }

    private fun continueAfterIntro() {
        if (selectedGame != null) launchGame() else openFolderPicker()
    }

    private var collectionGame = "chains"
    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()
    private fun showCollectionLauncher() {
        val root = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xff100c0a.toInt(), 0xff352016.toInt(), 0xff120e0c.toInt())
            )
        }
        val header = android.widget.TextView(this).apply {
            text = "GOD OF WAR"
            setTextColor(0xffffd18a.toInt())
            textSize = 27f
            typeface = android.graphics.Typeface.create("serif", android.graphics.Typeface.BOLD)
            gravity = android.view.Gravity.CENTER
            letterSpacing = .08f
            setShadowLayer(dp(5).toFloat(), 0f, dp(2).toFloat(), 0xff000000.toInt())
        }
        root.addView(header, android.widget.LinearLayout.LayoutParams(-1, dp(54)))
        val subtitle = android.widget.TextView(this).apply {
            text = "THE GOD OF WAR COLLECTION"
            setTextColor(0xffc9b7a2.toInt()); textSize = 10f
            gravity = android.view.Gravity.CENTER; letterSpacing = .28f
        }
        root.addView(subtitle, android.widget.LinearLayout.LayoutParams(-1, dp(20)))
        val goldRule = android.view.View(this).apply {
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0x00d7a45b, 0xffd7a45b.toInt(), 0xfff4d39b.toInt(), 0xffd7a45b.toInt(), 0x00d7a45b)
            )
        }
        val ruleLp = android.widget.LinearLayout.LayoutParams(-1, dp(2))
        ruleLp.topMargin = dp(5)
        root.addView(goldRule, ruleLp)

        val row = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.HORIZONTAL }
        val rowLp = android.widget.LinearLayout.LayoutParams(-1, 0, 1f)
        rowLp.topMargin = dp(10); rowLp.bottomMargin = dp(10)
        root.addView(row, rowLp)

        fun panelBackground(colors: IntArray): android.graphics.drawable.GradientDrawable =
            android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR, colors).apply {
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), 0xffc0925e.toInt())
            }
        fun actionButton(label: String, primary: Boolean): android.widget.Button =
            android.widget.Button(this).apply {
                text = label
                isAllCaps = false
                textSize = if (primary) 21f else 14f
                setTextColor(if (primary) android.graphics.Color.WHITE else 0xffffe4c0.toInt())
                typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
                background = android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                    if (primary) intArrayOf(0xff493326.toInt(),0xff120f0d.toInt(),0xff493326.toInt())
                    else intArrayOf(0xff38251c.toInt(),0xff17110e.toInt())
                ).apply { cornerRadius = dp(5).toFloat(); setStroke(dp(1), if(primary) 0xffbd8952.toInt() else 0xff76543b.toInt()) }
                stateListAnimator = null
                minHeight = 0
                minimumHeight = 0
                setPadding(dp(5), dp(3), dp(5), dp(3))
            }

        fun addGame(key: String, edition: String, accent: Int, colors: IntArray) {
            val col = android.widget.LinearLayout(this).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                gravity = android.view.Gravity.CENTER
                setPadding(dp(9), dp(10), dp(9), dp(10))
                background = panelBackground(colors)
            }
            val lp = android.widget.LinearLayout.LayoutParams(0, -1, 1f)
            row.addView(col, lp)
            val crest = android.widget.TextView(this).apply {
                text = "GOD OF WAR"
                setTextColor(accent); textSize = 19f
                typeface = android.graphics.Typeface.create("serif", android.graphics.Typeface.BOLD)
                gravity = android.view.Gravity.CENTER
                setShadowLayer(dp(4).toFloat(), 0f, dp(2).toFloat(), android.graphics.Color.BLACK)
            }
            col.addView(crest, android.widget.LinearLayout.LayoutParams(-1, dp(48)))
            val editionText = android.widget.TextView(this).apply {
                text = edition
                setTextColor(0xffffe8cc.toInt()); textSize = 11f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                gravity = android.view.Gravity.CENTER
                letterSpacing = .08f
            }
            col.addView(editionText, android.widget.LinearLayout.LayoutParams(-1, dp(30)))
            val spacer = android.view.View(this)
            col.addView(spacer, android.widget.LinearLayout.LayoutParams(1, 0, 1f))
            val play = actionButton("Играть", true)
            col.addView(play, android.widget.LinearLayout.LayoutParams(-1, dp(62)))
            play.setOnClickListener {
                collectionGame = key
                selectedGame = getSharedPreferences("game", MODE_PRIVATE).getString("uri_" + key, null)?.let { Uri.parse(it) }
                getSharedPreferences("game", MODE_PRIVATE).edit().putString("selected_game", key).apply()
                if (selectedGame != null) playIntroThenContinue() else openFolderPicker()
            }
            val choose = actionButton("Указать образ игры", false)
            val chooseLp = android.widget.LinearLayout.LayoutParams(-1, dp(48))
            chooseLp.topMargin = dp(9)
            col.addView(choose, chooseLp)
            choose.setOnClickListener {
                collectionGame = key
                selectedGame = null
                getSharedPreferences("game", MODE_PRIVATE).edit().putString("selected_game", key).apply()
                openFolderPicker()
            }
            val saved = getSharedPreferences("game", MODE_PRIVATE).getString("uri_" + key, null)
            val status = android.widget.TextView(this).apply {
                text = if (saved.isNullOrBlank()) "ОБРАЗ НЕ ВЫБРАН" else "ОБРАЗ СОХРАНЁН"
                setTextColor(if (saved.isNullOrBlank()) 0xffc5a58b.toInt() else 0xffa9c58f.toInt())
                textSize = 9f; gravity = android.view.Gravity.CENTER
            }
            val statusLp = android.widget.LinearLayout.LayoutParams(-1, dp(25))
            statusLp.topMargin = dp(4); col.addView(status, statusLp)
        }
        addGame("ghost", "GHOST OF SPARTA", 0xffe2d1c0.toInt(), intArrayOf(0xff35231d.toInt(),0xff17100e.toInt(),0xff241713.toInt()))
        val divider = android.view.View(this).apply { setBackgroundColor(0xffd4142b.toInt()) }
        val dividerLp = android.widget.LinearLayout.LayoutParams(dp(5), -1)
        dividerLp.leftMargin = dp(5); dividerLp.rightMargin = dp(5)
        row.addView(divider, dividerLp)
        addGame("chains", "CHAINS OF OLYMPUS", 0xffffd18a.toInt(), intArrayOf(0xff47301e.toInt(),0xff1b120d.toInt(),0xff2b1b12.toInt()))

        val bottom = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.HORIZONTAL }
        root.addView(bottom, android.widget.LinearLayout.LayoutParams(-1, dp(50)))
        val options = actionButton("ОПЦИИ", false)
        bottom.addView(options, android.widget.LinearLayout.LayoutParams(0, -1, 1f))
        val exit = actionButton("ВЫХОД", false)
        val exitLp = android.widget.LinearLayout.LayoutParams(0, -1, 1f)
        exitLp.leftMargin = dp(8); bottom.addView(exit, exitLp)
        options.setOnClickListener { showCollectionOptions() }
        exit.setOnClickListener { finishAffinity() }
        setContentView(root)
    }

    private fun showCollectionOptions() {
        val games = arrayOf("Chains of Olympus", "Ghost of Sparta")
        val keys = arrayOf("chains", "ghost")
        android.app.AlertDialog.Builder(this)
            .setTitle("ОПЦИИ • ВЫБОР ИГРЫ")
            .setItems(games) { _, which -> showGameOptions(keys[which], games[which]) }
            .setNegativeButton("ЗАКРЫТЬ", null)
            .show()
    }

    private fun showGameOptions(key: String, title: String) {
        val prefs = getSharedPreferences("gow_audio_video_" + key, MODE_PRIVATE)
        val buttonPrefs = getSharedPreferences("gow_audio_video", MODE_PRIVATE)
        val layoutPrefs = getSharedPreferences("psp_layout", MODE_PRIVATE)
        val root = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(4))
        }
        val opacityLabel = android.widget.TextView(this).apply {
            text = "Прозрачность кнопок: " + (buttonPrefs.getFloat("controls_opacity", .82f) * 100).toInt() + "%"
            textSize = 13f
        }
        root.addView(opacityLabel)
        val opacity = android.widget.SeekBar(this).apply {
            max = 80
            progress = (buttonPrefs.getFloat("controls_opacity", .82f) * 100).toInt().minus(20).coerceIn(0,80)
        }
        root.addView(opacity)
        opacity.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seek: android.widget.SeekBar, value: Int, fromUser: Boolean) {
                opacityLabel.text = "Прозрачность кнопок: ${value + 20}%"
            }
            override fun onStartTrackingTouch(seek: android.widget.SeekBar) {}
            override fun onStopTrackingTouch(seek: android.widget.SeekBar) {}
        })
        fun toggle(label: String, keyName: String, default: Boolean): android.widget.CheckBox {
            val check = android.widget.CheckBox(this).apply {
                text = label; isChecked = prefs.getBoolean(keyName, default)
            }
            root.addView(check)
            return check
        }
        val intro = toggle("Видеозаставка перед игрой", "introEnabled", true)
        val stretch = toggle("Заполнять весь экран", "stretch", true)
        val immersive = toggle("Скрывать системные панели", "immersive", true)
        val fps = toggle("Показывать FPS", "showFps", false)
        val hideLR = android.widget.CheckBox(this).apply { text = "Скрыть Перекат и Блок (L и R)"; isChecked = buttonPrefs.getBoolean("hide_lr_buttons", false) }
        root.addView(hideLR)
        val note = android.widget.TextView(this).apply {
            text = "Раскладка кнопок, их размер и расположение редактируются во время игры через кнопку «МЕНЮ». Раскладка и прозрачность кнопок общие для обеих частей; остальные параметры сохраняются отдельно."
            textSize = 11f; setTextColor(0xff777777.toInt()); setPadding(0,dp(8),0,0)
        }
        root.addView(note)
        android.app.AlertDialog.Builder(this)
            .setTitle("ОПЦИИ • " + title.uppercase())
            .setView(root)
            .setPositiveButton("СОХРАНИТЬ") { _, _ ->
                prefs.edit()
                    .putBoolean("introEnabled", intro.isChecked)
                    .putBoolean("stretch", stretch.isChecked)
                    .putBoolean("immersive", immersive.isChecked)
                    .putBoolean("showFps", fps.isChecked)
                    .apply()
                buttonPrefs.edit().putFloat("controls_opacity", (opacity.progress + 20) / 100f).putBoolean("hide_lr_buttons", hideLR.isChecked).apply()
                layoutPrefs.edit().putBoolean("shared_game_layout", true).apply()
            }
            .setNegativeButton("ОТМЕНА", null)
            .show()
    }
    private fun openFolderPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, pickFolder)
    }

    private fun findGameImage(folder: Uri): Uri? {
        val root = DocumentFile.fromTreeUri(this, folder) ?: return null
        val queue = java.util.ArrayDeque<Pair<DocumentFile, Int>>()
        queue.add(Pair(root, 0))
        var visited = 0
        val candidates = mutableListOf<DocumentFile>()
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
        // Prefer this build's game when a selected folder contains multiple PSP images.
        fun titleRank(file: DocumentFile): Int {
            val name = file.name?.lowercase() ?: return 10
            return if ((org.ppsspp.ppsspp.BuildConfig.IS_DUO && collectionGame == "ghost") || org.ppsspp.ppsspp.BuildConfig.IS_GHOST) {
                when {
                    "ghost of sparta" in name || "ghostofsparta" in name || "ghost_sparta" in name -> 0
                    else -> 10
                }
            } else if (org.ppsspp.ppsspp.BuildConfig.IS_COD) {
                when {
                    "roads to victory" in name || "roadstovictory" in name -> 0
                    "call of duty" in name || "callofduty" in name -> 1
                    else -> 10
                }
            } else {
                when {
                    "chains of olympus" in name || "chainsofolympus" in name -> 0
                    "god of war" in name || "god_of_war" in name || "gow" in name -> 1
                    else -> 10
                }
            }
        }
        return candidates.sortedWith(
            compareBy<DocumentFile> { titleRank(it) }
                .thenBy {
                    when (it.name?.substringAfterLast('.')?.lowercase()) {
                        "iso" -> 0
                        "cso" -> 1
                        "pbp" -> 2
                        else -> 3
                    }
                }
                .thenBy { it.name ?: "" }
        ).firstOrNull()?.uri
    }

    @Deprecated("Deprecated in Android API but supported for SAF result compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != pickFolder || resultCode != RESULT_OK) return
        val treeUri = data?.data ?: return
        val flags = data.flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        try {
            contentResolver.takePersistableUriPermission(treeUri, flags)
        } catch (_: SecurityException) {
            Toast.makeText(this, "Не удалось сохранить доступ к папке", Toast.LENGTH_LONG).show()
            openFolderPicker()
            return
        }

        Toast.makeText(this, "Ищу образ игры…", Toast.LENGTH_SHORT).show()
        Thread {
            val gameUri = findGameImage(treeUri)
            runOnUiThread {
                if (gameUri != null) {
                    selectedGame = gameUri
                    getSharedPreferences("game", MODE_PRIVATE).edit()
                        .putString("tree_uri_" + collectionGame, treeUri.toString())
                        .putString("uri_" + collectionGame, gameUri.toString())
                        .putString("uri", gameUri.toString())
                        .putString("selected_game", collectionGame).apply()
                    if (org.ppsspp.ppsspp.BuildConfig.IS_DUO) playIntroThenContinue() else launchGame()
                } else {
                    Toast.makeText(this, "В папке не найден ISO / CSO / PBP", Toast.LENGTH_LONG).show()
                    openFolderPicker()
                }
            }
        }.start()
    }

    private fun launchGame() {
        if (launchStarted) return
        val uri = selectedGame ?: run { openFolderPicker(); return }
        launchStarted = true
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setClassName(packageName, "com.gow.chains.GameActivity")
            addCategory(Intent.CATEGORY_DEFAULT)
            // PPSSPP's shortcut path is also used to register/preserve SAF URI grants.
            // Passing only Intent.data launches its UI but may leave the native loader without
            // a retained document grant on Android's Storage Access Framework.
            setDataAndType(uri, "application/octet-stream")
            putExtra(org.ppsspp.ppsspp.PpssppActivity.SHORTCUT_EXTRA_KEY, uri.toString())
            // Give PPSSPP its own writable memory-stick directory up front. This avoids
            // the first-run "choose PSP data folder" wizard and keeps saves inside this app.
            val pspData = java.io.File(filesDir, "PSP")
            pspData.mkdirs()
            putExtra(org.ppsspp.ppsspp.PpssppActivity.ARGS_EXTRA_KEY, "--memstick=${pspData.absolutePath} --skip-logo")
            clipData = android.content.ClipData.newRawUri("PSP game image", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        try {
            startActivity(intent)
            if (!org.ppsspp.ppsspp.BuildConfig.IS_DUO) finish()
        } catch (e: Exception) {
            launchStarted = false
            Toast.makeText(this, "Не удалось запустить игру: " + e.message, Toast.LENGTH_LONG).show()
            openFolderPicker()
        }
    }
}
