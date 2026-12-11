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
    private var launcherTapPool: android.media.SoundPool? = null
    private var launcherTapSoundId: Int = 0
    private var launcherTapLoaded = false

    private var lastLauncherTapAt = 0L
    private val artworkCache = HashMap<String, android.graphics.Bitmap>()
    private var lastStickNavAt = 0L

    private fun isClickableAt(view: View, x: Int, y: Int): Boolean {
        if (view.visibility != View.VISIBLE || view.alpha <= 0.05f) return false
        val location = IntArray(2)
        view.getLocationOnScreen(location)
        if (x < location[0] || y < location[1] ||
            x >= location[0] + view.width || y >= location[1] + view.height) return false
        if (view is android.view.ViewGroup) {
            for (i in view.childCount - 1 downTo 0) {
                if (isClickableAt(view.getChildAt(i), x, y)) return true
            }
        }
        return view.isClickable || view.isFocusable
    }

    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
        if (event.actionMasked == android.view.MotionEvent.ACTION_UP) {
            val root = window.decorView
            if (isClickableAt(root, event.rawX.toInt(), event.rawY.toInt())) playLauncherTap()
        }
        return super.dispatchTouchEvent(event)
    }

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.action == android.view.KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            when (event.keyCode) {
                android.view.KeyEvent.KEYCODE_DPAD_CENTER,
                android.view.KeyEvent.KEYCODE_ENTER,
                android.view.KeyEvent.KEYCODE_BUTTON_A -> {
                    val focused = currentFocus
                    if (focused != null && focused.isShown && focused.isEnabled && focused.isClickable) {
                        playLauncherTap()
                        focused.performClick()
                        return true
                    }
                }
                android.view.KeyEvent.KEYCODE_BUTTON_B,
                android.view.KeyEvent.KEYCODE_BACK -> {
                    if (event.keyCode == android.view.KeyEvent.KEYCODE_BUTTON_B) {
                        onBackPressed()
                        return true
                    }
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onGenericMotionEvent(event: android.view.MotionEvent): Boolean {
        if (event.action == android.view.MotionEvent.ACTION_MOVE &&
            event.isFromSource(android.view.InputDevice.SOURCE_JOYSTICK)) {
            val hatX = event.getAxisValue(android.view.MotionEvent.AXIS_HAT_X)
            val hatY = event.getAxisValue(android.view.MotionEvent.AXIS_HAT_Y)
            val axisX = if (kotlin.math.abs(hatX) > .35f) hatX else event.getAxisValue(android.view.MotionEvent.AXIS_X)
            val axisY = if (kotlin.math.abs(hatY) > .35f) hatY else event.getAxisValue(android.view.MotionEvent.AXIS_Y)
            val direction = when {
                axisX < -.55f -> View.FOCUS_LEFT
                axisX > .55f -> View.FOCUS_RIGHT
                axisY < -.55f -> View.FOCUS_UP
                axisY > .55f -> View.FOCUS_DOWN
                else -> 0
            }
            val now = android.os.SystemClock.uptimeMillis()
            if (direction != 0 && now - lastStickNavAt > 180L) {
                lastStickNavAt = now
                currentFocus?.focusSearch(direction)?.requestFocus()
                return true
            }
        }
        return super.onGenericMotionEvent(event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        initLauncherTapSound()
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        window.decorView.systemUiVisibility =
            (View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
             View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE)

        if (org.ppsspp.ppsspp.BuildConfig.IS_AC) {
            collectionGame = "bloodlines"
            selectedGame = getSharedPreferences("game", MODE_PRIVATE)
                .getString("uri_bloodlines", null)?.let { Uri.parse(it) }
            showAssassinsCreedLauncher()
            return
        }
        if (org.ppsspp.ppsspp.BuildConfig.IS_SOCOM) { collectionGame = "socom1"; showSocomLauncher(); return }
        if (org.ppsspp.ppsspp.BuildConfig.IS_DUO) { showCollectionLauncher(); return }
        selectedGame = getSharedPreferences("game", MODE_PRIVATE)
            .getString("uri", null)?.let { Uri.parse(it) }

        // The bundled intro is shared by both launcher editions.
        val introPrefs = if (org.ppsspp.ppsspp.BuildConfig.IS_DUO) "gow_audio_video_" + collectionGame else "gow_audio_video"
        val introEnabled = getSharedPreferences(introPrefs, MODE_PRIVATE)
            .getBoolean("introEnabled", !org.ppsspp.ppsspp.BuildConfig.IS_COD && !org.ppsspp.ppsspp.BuildConfig.IS_AC)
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
        val prefsName = if (org.ppsspp.ppsspp.BuildConfig.IS_DUO) "gow_audio_video_" + collectionGame else "gow_audio_video"
        val enabled = getSharedPreferences(prefsName, MODE_PRIVATE)
            .getBoolean("preLaunchSplashEnabled", true)
        if (enabled) {
            showLaunchBackdrop()
        } else {
            playIntroVideoThenContinue()
        }
    }

    private fun showLaunchBackdrop() {
        val key = collectionGame
        val root = FrameLayout(this).apply { setBackgroundColor(android.graphics.Color.BLACK) }
        root.addView(gameplayArtwork(key), FrameLayout.LayoutParams(-1, -1))
        root.addView(View(this).apply {
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0x9905080b.toInt(), 0x00101010, 0xcc050607.toInt())
            )
        }, FrameLayout.LayoutParams(-1, -1))
        val info = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(dp(26), dp(22), dp(26), dp(24))
        }
        info.addView(android.widget.TextView(this).apply {
            text = "GOD OF WAR  /  PSP COLLECTION"
            textSize = 11f; letterSpacing = .22f
            setTextColor(0xffd7a17a.toInt())
        })
        info.addView(android.widget.TextView(this).apply {
            text = if (key == "ghost") "GHOST OF SPARTA" else "CHAINS OF OLYMPUS"
            textSize = 30f; letterSpacing = .04f
            setTextColor(0xfff3eee8.toInt())
            typeface = android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD)
            setShadowLayer(dp(5).toFloat(), 0f, dp(2).toFloat(), android.graphics.Color.BLACK)
        })
        info.addView(android.widget.TextView(this).apply {
            text = "PREPARING YOUR JOURNEY"
            textSize = 10f; letterSpacing = .18f
            setTextColor(0xffd1d5d7.toInt()); setPadding(0, dp(8), 0, 0)
        })
        root.addView(info, FrameLayout.LayoutParams(-1, -2, android.view.Gravity.TOP))
        val progress = android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; progress = 0
            progressTintList = android.content.res.ColorStateList.valueOf(0xffb7473d.toInt())
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(0x66888888)
        }
        root.addView(progress, FrameLayout.LayoutParams(-1, dp(3), android.view.Gravity.BOTTOM))
        setContentView(root)
        progress.animate().alpha(1f).setDuration(250).start()
        progress.postDelayed({ progress.progress = 100 }, 3500)
        root.postDelayed({ playIntroVideoThenContinue() }, 4000L)
    }

    private fun playIntroVideoThenContinue() {
        val introFile = java.io.File(cacheDir, "psp_intro.mp4")
        try {
            // Keep the bundled video in cache between launches. Re-copy only if
            // the cached asset is missing or clearly incomplete.
            if (!introFile.isFile || introFile.length() < 1024L) {
                val tempFile = java.io.File(cacheDir, "psp_intro.mp4.tmp")
                assets.open("intro.mp4").use { input ->
                    java.io.FileOutputStream(tempFile).use { output -> input.copyTo(output) }
                }
                if (!tempFile.isFile || tempFile.length() < 1024L ||
                    !tempFile.renameTo(introFile)) {
                    tempFile.delete()
                    continueAfterIntro()
                    return
                }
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
    private fun ensureArtAssets(): java.io.File {
        val directory = java.io.File(cacheDir, "gow_art")
        val marker = java.io.File(directory, ".ready")
        if (marker.isFile) return directory
        directory.mkdirs()
        assets.open("gow_art.zip").use { raw ->
            java.util.zip.ZipInputStream(raw).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    val output = java.io.File(directory, entry.name)
                    val canonicalRoot = directory.canonicalPath + java.io.File.separator
                    if (!output.canonicalPath.startsWith(canonicalRoot)) {
                        throw SecurityException("Invalid bundled asset path")
                    }
                    if (entry.isDirectory) output.mkdirs() else {
                        output.parentFile?.mkdirs()
                        java.io.FileOutputStream(output).use { stream -> zip.copyTo(stream) }
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        }
        marker.writeText("ok")
        return directory
    }

    private fun launcherTapFile(): java.io.File {
        val target = java.io.File(cacheDir, "Vibor.mp3")
        if (!target.isFile || target.length() < 512L) {
            assets.open("Vibor.mp3").use { input ->
                java.io.FileOutputStream(target).use { output -> input.copyTo(output) }
            }
        }
        return target
    }

    private fun initLauncherTapSound() {
        try {
            val tapFile = launcherTapFile()
            val attributes = android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val pool = android.media.SoundPool.Builder()
                .setMaxStreams(4)
                .setAudioAttributes(attributes)
                .build()
            launcherTapPool = pool
            pool.setOnLoadCompleteListener { _, sampleId, status ->
                if (sampleId == launcherTapSoundId && status == 0) launcherTapLoaded = true
            }
            launcherTapSoundId = pool.load(tapFile.absolutePath, 1)
        } catch (_: Exception) {
            launcherTapLoaded = false
        }
    }

    private fun playLauncherTap() {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastLauncherTapAt < 85L) return
        lastLauncherTapAt = now
        val pool = launcherTapPool
        if (pool != null && launcherTapLoaded && launcherTapSoundId != 0) {
            if (pool.play(launcherTapSoundId, 1f, 1f, 1, 0, 1f) != 0) return
        }
        // Decode from the actual bundled Vibor.mp3; do not depend on a missing art ZIP.
        try {
            val tapFile = launcherTapFile()
            android.media.MediaPlayer().apply {
                setAudioAttributes(android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build())
                setDataSource(tapFile.absolutePath)
                setOnCompletionListener { it.release() }
                setOnErrorListener { player, _, _ -> player.release(); true }
                prepare()
                start()
            }
        } catch (_: Exception) {}
    }

    override fun onDestroy() {
        launcherTapPool?.release()
        launcherTapPool = null
        launcherTapLoaded = false
        super.onDestroy()
    }
    // Decode artwork close to display size to reduce RAM use and garbage collection.
    private fun decodeLauncherBitmap(file: java.io.File): android.graphics.Bitmap? {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        // Launcher cards are far smaller than the source artwork; cap decoded
        // dimensions so 1080p/4K source files do not occupy excessive heap memory.
        val targetW = (resources.displayMetrics.widthPixels * 1.35f).toInt().coerceIn(1, 960)
        val targetH = (resources.displayMetrics.heightPixels * 1.35f).toInt().coerceIn(1, 540)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= targetW &&
               bounds.outHeight / (sample * 2) >= targetH) sample *= 2
        return android.graphics.BitmapFactory.decodeFile(file.absolutePath,
            android.graphics.BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = android.graphics.Bitmap.Config.RGB_565
                inDither = true
            })
    }

    private fun launchPs2Collection() {
        val targetPackage = "com.gow.ps2mobilecollection"
        val launchIntent = try { packageManager.getLaunchIntentForPackage(targetPackage) }
            catch (_: Exception) { null }
        if (launchIntent == null) {
            android.widget.Toast.makeText(this,
                "God of War PS2 Collection не установлена", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        try {
            startActivity(launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: android.content.ActivityNotFoundException) {
            android.widget.Toast.makeText(this,
                "Не удалось открыть God of War PS2 Collection", android.widget.Toast.LENGTH_LONG).show()
        }
    }

    private fun artworkView(assetName: String): View {
        return try {
            val bitmap = artworkCache[assetName] ?: run {
                val imageFile = java.io.File(ensureArtAssets(), assetName)
                val decoded = decodeLauncherBitmap(imageFile)
                    ?: throw IllegalStateException("Missing launcher artwork: $assetName")
                artworkCache[assetName] = decoded
                decoded
            }
            android.widget.ImageView(this).apply {
                setImageBitmap(bitmap)
                scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                adjustViewBounds = false
                contentDescription = null
            }
        } catch (_: Exception) {
            CinematicArtView(this, if (assetName.contains("ghost")) "ghost" else "chains", true)
        }
    }

    private fun coverArtwork(key: String): View =
        artworkView(if (key == "ghost") "gow_ghost_cover.webp" else "gow_chains_cover.webp")

    private fun gameplayArtwork(key: String): View =
        artworkView(if (key == "ghost") "gow_ghost_gameplay.webp" else "gow_chains_gameplay.webp")

    private fun showAssassinsCreedLauncher() {
        // Dedicated single-title launcher for the Assassin's Creed Bloodlines flavor.
        val saved = getSharedPreferences("game", MODE_PRIVATE)
        val root = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER
            setPadding(dp(28), dp(20), dp(28), dp(20))
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xff080d12.toInt(), 0xff17232b.toInt(), 0xff05080c.toInt())
            )
        }
        val eyebrow = android.widget.TextView(this).apply {
            text = "PSP  /  OFFLINE COLLECTION"
            textSize = 11f
            letterSpacing = .24f
            setTextColor(0xffa9b6bc.toInt())
            gravity = android.view.Gravity.CENTER
        }
        root.addView(eyebrow, android.widget.LinearLayout.LayoutParams(-1, dp(28)))
        val title = android.widget.TextView(this).apply {
            text = "ASSASSIN’S CREED"
            textSize = 30f
            letterSpacing = .06f
            gravity = android.view.Gravity.CENTER
            setTextColor(0xfff0f2f2.toInt())
            typeface = android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD)
            setShadowLayer(dp(7).toFloat(), 0f, dp(2).toFloat(), 0xff000000.toInt())
        }
        root.addView(title, android.widget.LinearLayout.LayoutParams(-1, dp(48)))
        val subtitle = android.widget.TextView(this).apply {
            text = "BLOODLINES"
            textSize = 19f
            letterSpacing = .32f
            gravity = android.view.Gravity.CENTER
            setTextColor(0xffb74b42.toInt())
            typeface = android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD)
        }
        root.addView(subtitle, android.widget.LinearLayout.LayoutParams(-1, dp(34)))
        val status = android.widget.TextView(this).apply {
            text = if (selectedGame != null) "ОБРАЗ ИГРЫ ВЫБРАН" else "ВЫБЕРИ ISO / CSO / PBP ФАЙЛ ИГРЫ"
            textSize = 11f
            letterSpacing = .08f
            gravity = android.view.Gravity.CENTER
            setTextColor(if (selectedGame != null) 0xffa9c9a9.toInt() else 0xffaab2b7.toInt())
            setPadding(0, dp(12), 0, dp(18))
        }
        root.addView(status, android.widget.LinearLayout.LayoutParams(-1, dp(48)))
        fun actionButton(label: String, primary: Boolean, action: () -> Unit): android.widget.Button {
            return android.widget.Button(this).apply {
                text = label
                isAllCaps = false
                textSize = 13f
                setTextColor(0xfff1f3f4.toInt())
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(if (primary) 0xff823a35.toInt() else 0xff27333a.toInt())
                    setStroke(dp(1), if (primary) 0xffc17a69.toInt() else 0xff71818a.toInt())
                    cornerRadius = dp(3).toFloat()
                }
                isFocusable = true
                setOnClickListener { playLauncherTap(); action() }
            }
        }
        val play = actionButton("ИГРАТЬ", true) {
            if (selectedGame == null) openFolderPicker() else launchGame()
        }
        root.addView(play, android.widget.LinearLayout.LayoutParams(dp(250), dp(48)).apply {
            gravity = android.view.Gravity.CENTER
            bottomMargin = dp(10)
        })
        val choose = actionButton("ВЫБРАТЬ ИГРУ", false) { openFolderPicker() }
        root.addView(choose, android.widget.LinearLayout.LayoutParams(dp(250), dp(44)).apply {
            gravity = android.view.Gravity.CENTER
        })
        val footer = android.widget.TextView(this).apply {
            text = "УПРАВЛЕНИЕ PSP  •  СОХРАНЕНИЯ ЛОКАЛЬНО  •  БЕЗ СЕТИ"
            textSize = 9f
            letterSpacing = .08f
            gravity = android.view.Gravity.CENTER
            setTextColor(0xff78868e.toInt())
            setPadding(0, dp(24), 0, 0)
        }
        root.addView(footer, android.widget.LinearLayout.LayoutParams(-1, dp(44)))
        setContentView(root)
        play.requestFocus()
    }

    private fun showSocomLauncher() {
        val saved = getSharedPreferences("game", MODE_PRIVATE)
        val games = listOf(
            Triple("socom1", "FIRETEAM BRAVO", "SOCOM: U.S. NAVY SEALs"),
            Triple("socom2", "FIRETEAM BRAVO 2", "SOCOM: U.S. NAVY SEALs"),
            Triple("socom3", "FIRETEAM BRAVO 3", "SOCOM: U.S. NAVY SEALs")
        )
        val root = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(dp(24), dp(14), dp(24), dp(14))
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xff101a20.toInt(), 0xff26343a.toInt(), 0xff070b0e.toInt())
            )
        }
        root.addView(android.widget.TextView(this).apply {
            text = "PSP  /  TACTICAL COLLECTION"
            textSize = 10f; letterSpacing = .24f; gravity = android.view.Gravity.CENTER
            setTextColor(0xffa9bdc5.toInt())
        }, android.widget.LinearLayout.LayoutParams(-1, dp(26)))
        root.addView(android.widget.TextView(this).apply {
            text = "SOCOM"
            textSize = 38f; letterSpacing = .18f; gravity = android.view.Gravity.CENTER
            setTextColor(0xffe8f0ef.toInt())
            typeface = android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD)
            setShadowLayer(dp(6).toFloat(), 0f, dp(2).toFloat(), 0xff000000.toInt())
        }, android.widget.LinearLayout.LayoutParams(-1, dp(52)))
        root.addView(android.widget.TextView(this).apply {
            text = "U.S. NAVY SEALS  /  FIRETEAM BRAVO TRILOGY"
            textSize = 10f; letterSpacing = .16f; gravity = android.view.Gravity.CENTER
            setTextColor(0xffa9b7b9.toInt())
        }, android.widget.LinearLayout.LayoutParams(-1, dp(28)))
        val scroll = android.widget.ScrollView(this).apply { isFillViewport = true }
        val list = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER
            setPadding(0, dp(8), 0, dp(8))
        }
        for ((key, title, series) in games) {
            val uri = saved.getString("uri_" + key, null)
            val exists = !uri.isNullOrBlank() && runCatching {
                DocumentFile.fromSingleUri(this, Uri.parse(uri))?.exists() == true
            }.getOrDefault(false)
            val card = android.widget.LinearLayout(this).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                setPadding(dp(16), dp(10), dp(16), dp(10))
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(0xdd10191e.toInt())
                    setStroke(dp(1), if (exists) 0xff7c9b91.toInt() else 0xff53636a.toInt())
                    cornerRadius = dp(4).toFloat()
                }
            }
            list.addView(card, android.widget.LinearLayout.LayoutParams(-1, dp(112)).apply {
                bottomMargin = dp(9)
            })
            card.addView(android.widget.TextView(this).apply {
                text = series; textSize = 9f; letterSpacing = .14f
                setTextColor(0xff8da7aa.toInt())
            })
            card.addView(android.widget.TextView(this).apply {
                text = title; textSize = 21f; letterSpacing = .05f
                setTextColor(0xffe8eeee.toInt())
                typeface = android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD)
                setPadding(0, dp(3), 0, dp(3))
            })
            card.addView(android.widget.TextView(this).apply {
                text = if (exists) "ОБРАЗ ВЫБРАН  •  ГОТОВО К ЗАПУСКУ" else "ISO / CSO / PBP  •  ВЫБЕРИ ОБРАЗ ИГРЫ"
                textSize = 9f; setTextColor(if (exists) 0xffa9cdb5.toInt() else 0xffaeb9bd.toInt())
            })
            card.isClickable = true
            card.setOnClickListener {
                playLauncherTap()
                collectionGame = key
                selectedGame = uri?.let { Uri.parse(it) }
                saved.edit().putString("selected_game", key).apply()
                if (selectedGame == null) openFolderPicker() else launchGame()
            }
        }
        scroll.addView(list)
        root.addView(scroll, android.widget.LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(android.widget.TextView(this).apply {
            text = "СВОИ ОБРАЗЫ ИГР  •  ОФЛАЙН  •  PPSSPP"
            textSize = 9f; letterSpacing = .10f; gravity = android.view.Gravity.CENTER
            setTextColor(0xff819096.toInt()); setPadding(0, dp(8), 0, dp(4))
        }, android.widget.LinearLayout.LayoutParams(-1, dp(28)))
        setContentView(root)
    }

    private fun showCollectionLauncher() {
        val saved=getSharedPreferences("game",MODE_PRIVATE)
        val root=android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(dp(20), dp(10), dp(20), dp(10))
            background = try {
                val image = decodeLauncherBitmap(java.io.File(ensureArtAssets(), "gow_menu_background.webp")) ?: throw IllegalStateException("Invalid in-game background screenshot")
                android.graphics.drawable.BitmapDrawable(resources, image).apply {
                    gravity = android.view.Gravity.FILL
                    colorFilter = android.graphics.PorterDuffColorFilter(
                        0x9905080b.toInt(), android.graphics.PorterDuff.Mode.SRC_OVER
                    )
                }
            } catch (error: Exception) {
                android.util.Log.e("GOW_ART", "Could not load in-game menu screenshot", error)
                android.graphics.drawable.ColorDrawable(0xff080a0d.toInt())
            }
        }
        val top=android.widget.LinearLayout(this).apply{orientation=android.widget.LinearLayout.HORIZONTAL;gravity=android.view.Gravity.CENTER_VERTICAL}
        top.addView(android.widget.TextView(this).apply{text="GOD OF WAR  /  PSP COLLECTION";textSize=17f;letterSpacing=.12f;setTextColor(0xffe5e8ea.toInt());typeface=android.graphics.Typeface.create("sans-serif-condensed",android.graphics.Typeface.BOLD)},android.widget.LinearLayout.LayoutParams(0,dp(44),1f))
        fun icon(g:String,action:()->Unit)=android.widget.TextView(this).apply{text=g;textSize=22f;gravity=android.view.Gravity.CENTER;setTextColor(0xffd9dfe2.toInt());background=android.graphics.drawable.GradientDrawable().apply{shape=android.graphics.drawable.GradientDrawable.OVAL;setColor(0x332c3338);setStroke(dp(1),0xff596167.toInt())};setOnClickListener{playLauncherTap();action()}}
        top.addView(icon("⚙"){showCollectionOptions()},android.widget.LinearLayout.LayoutParams(dp(42),dp(42)).apply{leftMargin=dp(8)})
        top.addView(icon("➤"){try{startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://t.me/portistarihigr")))}catch(_:Exception){}},android.widget.LinearLayout.LayoutParams(dp(42),dp(42)).apply{leftMargin=dp(8)})
        root.addView(top)
        // BO6-HQ-inspired navigation strip, re-themed for the God of War collection.
        val hqNav = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(8))
        }
        fun navTab(label: String, selected: Boolean = false, action: () -> Unit) {
            val tab = android.widget.TextView(this).apply {
                text = label
                textSize = 10f
                letterSpacing = .12f
                gravity = android.view.Gravity.CENTER
                setPadding(dp(13), dp(9), dp(13), dp(9))
                setTextColor(if (selected) 0xffffc2a0.toInt() else 0xff9da5a9.toInt())
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(if (selected) 0x332f1715 else 0x00101010)
                    setStroke(dp(1), if (selected) 0xff8e3c34.toInt() else 0x00505050)
                    cornerRadius = dp(2).toFloat()
                }
                setOnClickListener { playLauncherTap(); action() }
            }
            hqNav.addView(tab, android.widget.LinearLayout.LayoutParams(-2, dp(34)).apply {
                rightMargin = dp(7)
            })
        }
        navTab("ГЛАВНАЯ", true) { showCollectionLauncher() }
        navTab("НАСТРОЙКИ") { showCollectionOptions() }
        navTab("СООБЩЕСТВО") {
            try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/portistarihigr"))) } catch (_: Exception) {}
        }
        root.addView(hqNav)
        val hero = android.widget.LinearLayout(this).apply { orientation=android.widget.LinearLayout.VERTICAL; setPadding(dp(2),dp(8),0,dp(8)) }
        hero.addView(android.widget.TextView(this).apply {
            text="HQ  /  THE GODS WILL FALL"; textSize=10f; letterSpacing=.30f
            setTextColor(0xffc45a50.toInt()); typeface=android.graphics.Typeface.create("sans-serif-condensed",android.graphics.Typeface.BOLD)
        })
        hero.addView(android.widget.TextView(this).apply {
            text="GOD OF WAR"; textSize=31f; letterSpacing=.055f
            setTextColor(0xfff0eeee.toInt()); typeface=android.graphics.Typeface.create("serif",android.graphics.Typeface.BOLD)
            setShadowLayer(dp(5).toFloat(),0f,dp(2).toFloat(),0xff000000.toInt())
        })
        hero.addView(android.widget.TextView(this).apply {
            text="PLAY THE LEGEND  /  PSP COLLECTION"; textSize=9f; letterSpacing=.18f
            setTextColor(0xffaab0b3.toInt())
        })
        hero.addView(android.view.View(this).apply {
            background=android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,intArrayOf(0xffa53a32.toInt(),0x668e3430,0x008e3430))
        },android.widget.LinearLayout.LayoutParams(dp(210),dp(2)).apply{topMargin=dp(8)})
        root.addView(hero)
        root.addView(android.widget.TextView(this).apply{text="SELECT YOUR GAME";textSize=10f;letterSpacing=.24f;setTextColor(0xffc2c7c9.toInt());setPadding(dp(2),dp(2),0,dp(7))})
        val scroll=android.widget.HorizontalScrollView(this).apply{isHorizontalScrollBarEnabled=false;overScrollMode=View.OVER_SCROLL_NEVER}
        val row=android.widget.LinearLayout(this).apply{orientation=android.widget.LinearLayout.HORIZONTAL}
        scroll.addView(row,android.widget.FrameLayout.LayoutParams(-2,-1));root.addView(scroll,android.widget.LinearLayout.LayoutParams(-1,0,1f))
        fun bg(ok:Boolean)=android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR,if(ok)intArrayOf(0xff55595b.toInt(),0xff1b2023.toInt(),0xff090b0d.toInt()) else intArrayOf(0xff373b3d.toInt(),0xff24282a.toInt(),0xff171a1c.toInt())).apply{cornerRadius=dp(3).toFloat();setStroke(dp(1),if(ok)0xffaab4ba.toInt() else 0xff596166.toInt())}
        fun addGame(key:String,label:String){
            val uri=saved.getString("uri_"+key,null);val ok=!uri.isNullOrBlank() && runCatching { DocumentFile.fromSingleUri(this, Uri.parse(uri))?.exists() == true }.getOrDefault(false)
            val card=android.widget.LinearLayout(this).apply{
                isFocusable = true
                isFocusableInTouchMode = true
                setOnFocusChangeListener { view, focused ->
                    view.animate().scaleX(if (focused) 1.025f else 1f)
                        .scaleY(if (focused) 1.025f else 1f).setDuration(140).start()
                }
                orientation=android.widget.LinearLayout.VERTICAL
                setPadding(dp(9),dp(9),dp(9),dp(9))
                background=android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                    if(ok) intArrayOf(0xff292b2d.toInt(),0xff111315.toInt()) else intArrayOf(0xff292b2d.toInt(),0xff17191b.toInt())
                ).apply { cornerRadius=dp(3).toFloat(); setStroke(dp(1),if(ok)0xffb34b40.toInt() else 0xff555b5e.toInt()) }
                alpha=1f
                elevation=dp(5).toFloat()
            }
            row.addView(card,android.widget.LinearLayout.LayoutParams(dp(248),-1).apply{rightMargin=dp(12)})
            val art=android.widget.FrameLayout(this).apply{clipToOutline=true;background=android.graphics.drawable.GradientDrawable().apply{cornerRadius=dp(2).toFloat()}}
            card.addView(art,android.widget.LinearLayout.LayoutParams(-1,0,1f))
            art.addView(coverArtwork(key),android.widget.FrameLayout.LayoutParams(-1,-1))
            val artShade=android.view.View(this).apply{background=android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,intArrayOf(0x00101010,0x33101010,0xee08090a.toInt()))}
            art.addView(artShade,android.widget.FrameLayout.LayoutParams(-1,-1))
            art.addView(android.widget.TextView(this).apply{
                text=if(key=="ghost")"GHOST OF SPARTA" else "CHAINS OF OLYMPUS"
                gravity=android.view.Gravity.BOTTOM or android.view.Gravity.CENTER_HORIZONTAL
                setPadding(dp(8),0,dp(8),dp(13));textSize=19f;letterSpacing=.035f
                setTextColor(if(ok)0xfff3eeee.toInt() else 0xff9b9fa1.toInt())
                typeface=android.graphics.Typeface.create("sans-serif-condensed",android.graphics.Typeface.BOLD)
                setShadowLayer(dp(4).toFloat(),0f,dp(2).toFloat(),android.graphics.Color.BLACK)
            },android.widget.FrameLayout.LayoutParams(-1,-1))
            card.addView(android.widget.TextView(this).apply{text=label;textSize=10f;letterSpacing=.12f;setTextColor(0xffd6dadd.toInt());setPadding(0,dp(9),0,dp(6))})
            card.addView(android.widget.TextView(this).apply{text=if(ok)"ГОТОВО К ЗАПУСКУ" else "НЕДОСТАТОЧНО ФАЙЛОВ ДЛЯ ЗАПУСКА ИГРЫ, УСТАНОВИТЕ ИГРУ ИЛИ DLC";textSize=9f;minHeight=dp(34);setTextColor(if(ok)0xffb8c8b7.toInt() else 0xffb4b8ba.toInt())})
            val play=android.widget.Button(this).apply{text=if(ok)"ИГРАТЬ" else "УСТАНОВИТЬ ИГРУ / DLC";isAllCaps=false;textSize=12f;setTextColor(0xfff1f3f4.toInt());background=android.graphics.drawable.GradientDrawable().apply{setColor(0xff30373b.toInt());setStroke(dp(1),0xff7c898f.toInt());cornerRadius=dp(2).toFloat()}}
            card.addView(play,android.widget.LinearLayout.LayoutParams(-1,dp(42)))
            play.setOnClickListener{playLauncherTap();collectionGame=key;selectedGame=uri?.let{Uri.parse(it)};saved.edit().putString("selected_game",key).apply();if(selectedGame==null)android.app.AlertDialog.Builder(this).setTitle("ИГРА НЕ НАЙДЕНА").setMessage("Для запуска нужно установить игру или DLC. Укажите папку с ISO, CSO или PBP.").setPositiveButton("ВЫБРАТЬ ПАПКУ"){_,_->openFolderPicker()}.setNegativeButton("ОТМЕНА",null).show() else playIntroThenContinue()}
            card.setOnClickListener{showGameDetails(key, label, uri, ok)}
        }
        addGame("chains","CHAINS OF OLYMPUS");addGame("ghost","GHOST OF SPARTA")
        // Direct launch tile for the separately installed PS2 Collection.
        val ps2Card=android.widget.LinearLayout(this).apply {
            orientation=android.widget.LinearLayout.VERTICAL
            setPadding(dp(9),dp(9),dp(9),dp(9))
            background=android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xff292b2d.toInt(),0xff111315.toInt())
            ).apply { cornerRadius=dp(3).toFloat(); setStroke(dp(1),0xff8e7770.toInt()) }
            isFocusable=true
            isClickable=true
            elevation=dp(5).toFloat()
            setOnFocusChangeListener { view, focused ->
                view.animate().scaleX(if(focused)1.025f else 1f)
                    .scaleY(if(focused)1.025f else 1f).setDuration(140).start()
            }
        }
        row.addView(ps2Card,android.widget.LinearLayout.LayoutParams(dp(248),-1).apply{rightMargin=dp(12)})
        val ps2Art=android.widget.FrameLayout(this).apply {
            clipToOutline=true
            background=android.graphics.drawable.GradientDrawable().apply{cornerRadius=dp(2).toFloat()}
        }
        ps2Card.addView(ps2Art,android.widget.LinearLayout.LayoutParams(-1,0,1f))
        ps2Art.addView(artworkView("gow_menu_background.webp"),android.widget.FrameLayout.LayoutParams(-1,-1))
        ps2Art.addView(android.view.View(this).apply {
            background=android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0x22101010,0x55101010,0xf008090a.toInt())
            )
        },android.widget.FrameLayout.LayoutParams(-1,-1))
        ps2Art.addView(android.widget.TextView(this).apply {
            text="GOD OF WAR"
            gravity=android.view.Gravity.BOTTOM or android.view.Gravity.CENTER_HORIZONTAL
            setPadding(dp(8),0,dp(8),dp(13))
            textSize=21f;letterSpacing=.035f
            setTextColor(0xfff3eeee.toInt())
            typeface=android.graphics.Typeface.create("serif",android.graphics.Typeface.BOLD)
            setShadowLayer(dp(4).toFloat(),0f,dp(2).toFloat(),android.graphics.Color.BLACK)
        },android.widget.FrameLayout.LayoutParams(-1,-1))
        ps2Card.addView(android.widget.TextView(this).apply {
            text="PS2 COLLECTION";textSize=10f;letterSpacing=.12f
            setTextColor(0xffd6dadd.toInt());setPadding(0,dp(9),0,dp(6))
        })
        ps2Card.addView(android.widget.TextView(this).apply {
            text="ОТКРЫТЬ УСТАНОВЛЕННУЮ PS2 COLLECTION"
            textSize=9f;minHeight=dp(34);setTextColor(0xffb8c8b7.toInt())
        })
        val ps2Launch=android.widget.Button(this).apply {
            text="ЗАПУСТИТЬ PS2 COLLECTION";isAllCaps=false;textSize=11f
            setTextColor(0xfff1f3f4.toInt())
            background=android.graphics.drawable.GradientDrawable().apply{
                setColor(0xff30373b.toInt());setStroke(dp(1),0xff9b7770.toInt());cornerRadius=dp(2).toFloat()
            }
        }
        ps2Card.addView(ps2Launch,android.widget.LinearLayout.LayoutParams(-1,dp(42)))
        ps2Launch.setOnClickListener { playLauncherTap(); launchPs2Collection() }
        ps2Card.setOnClickListener { playLauncherTap(); launchPs2Collection() }
        root.addView(android.widget.TextView(this).apply{text="GOD OF WAR PSP COLLECTION  •  OFFLINE GAME LIBRARY";setTextColor(0xff7f898e.toInt());textSize=9f;letterSpacing=.12f;gravity=android.view.Gravity.CENTER_VERTICAL},android.widget.LinearLayout.LayoutParams(-1,dp(28)))
        setContentView(root)
    }

    private fun showGameDetails(key: String, label: String, savedUri: String?, available: Boolean) {
        collectionGame = key
        val title = if (key == "ghost") "GHOST OF SPARTA" else "CHAINS OF OLYMPUS"
        val root = FrameLayout(this).apply { setBackgroundColor(android.graphics.Color.BLACK) }
        root.addView(gameplayArtwork(key), FrameLayout.LayoutParams(-1, -1))
        root.addView(View(this).apply {
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0x9905080b.toInt(), 0x2205080b, 0xee050607.toInt())
            )
        }, FrameLayout.LayoutParams(-1, -1))
        val back = android.widget.TextView(this).apply {
            text = "‹  НАЗАД"; textSize = 13f; letterSpacing = .08f
            setTextColor(0xfff0e8df.toInt()); setPadding(dp(22), dp(18), dp(22), dp(18))
            isClickable = true; isFocusable = true
            setOnClickListener { playLauncherTap(); showLauncherHome() }
        }
        root.addView(back, FrameLayout.LayoutParams(-2, -2, android.view.Gravity.TOP or android.view.Gravity.START))
        val info = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(dp(28), dp(16), dp(28), dp(24))
        }
        info.addView(android.widget.TextView(this).apply {
            text = "GOD OF WAR  /  PSP COLLECTION"
            textSize = 10f; letterSpacing = .2f; setTextColor(0xffd4a17b.toInt())
        })
        info.addView(android.widget.TextView(this).apply {
            text = title; textSize = 34f; letterSpacing = .025f
            setTextColor(0xfff4eee8.toInt())
            typeface = android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD)
            setShadowLayer(dp(5).toFloat(), 0f, dp(2).toFloat(), android.graphics.Color.BLACK)
            setPadding(0, dp(7), 0, dp(8))
        })
        info.addView(android.widget.TextView(this).apply {
            text = if (key == "ghost")
                "История Кратоса до событий оригинальной трилогии. Путешествие по мифологической Греции, сражения с богами и титанами."
            else
                "Приквел к первой части God of War. Кратос отправляется в опасное путешествие, чтобы спасти мир от вечной тьмы."
            textSize = 14f; setTextColor(0xffe1e1df.toInt()); maxWidth = dp(520)
            setShadowLayer(dp(3).toFloat(), 0f, dp(1).toFloat(), android.graphics.Color.BLACK)
        })
        info.addView(android.widget.TextView(this).apply {
            text = if (available) "СТАТУС  •  ИГРА УСТАНОВЛЕНА" else "СТАТУС  •  НУЖНЫ ФАЙЛЫ ИГРЫ / DLC"
            textSize = 10f; letterSpacing = .13f
            setTextColor(if (available) 0xffc4d5bd.toInt() else 0xffc2c6c8.toInt())
            setPadding(0, dp(13), 0, 0)
        })
        val infoParams = FrameLayout.LayoutParams(-1, -2, android.view.Gravity.TOP)
        infoParams.topMargin = dp(68)
        root.addView(info, infoParams)
        val actions = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(dp(24), dp(12), dp(24), dp(18))
        }
        val play = android.widget.Button(this).apply {
            text = if (available) "ИГРАТЬ" else "УСТАНОВИТЬ ИГРУ / DLC"
            isAllCaps = false; textSize = 14f
            setTextColor(0xfff4eeee.toInt())
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0xff842e29.toInt()); setStroke(dp(1), 0xffd08b70.toInt()); cornerRadius = dp(3).toFloat()
            }
            isFocusable = true
            setOnClickListener {
                playLauncherTap()
                selectedGame = savedUri?.let { Uri.parse(it) }
                getSharedPreferences("game", MODE_PRIVATE).edit().putString("selected_game", key).apply()
                if (selectedGame == null) {
                    android.app.AlertDialog.Builder(this@MainActivity)
                        .setTitle("ИГРА НЕ НАЙДЕНА")
                        .setMessage("Для запуска нужно установить игру или DLC. Укажите папку с ISO, CSO или PBP.")
                        .setPositiveButton("ВЫБРАТЬ ПАПКУ") { _, _ -> openFolderPicker() }
                        .setNegativeButton("ОТМЕНА", null).show()
                } else playIntroThenContinue()
            }
        }
        actions.addView(play, android.widget.LinearLayout.LayoutParams(dp(220), dp(48)))
        root.addView(actions, FrameLayout.LayoutParams(-1, -2, android.view.Gravity.BOTTOM))
        setContentView(root)
        root.alpha = 0f
        root.animate().alpha(1f).setDuration(260L).start()
        play.requestFocus()
    }

    private fun showLauncherHome() {
        // Recreate the launcher surface without restarting the Activity.
        recreate()
    }

    private fun showCollectionOptions() {
        val key = getSharedPreferences("game", MODE_PRIVATE).getString("selected_game", "chains") ?: "chains"
        val title = if (key == "ghost") "GHOST OF SPARTA" else "CHAINS OF OLYMPUS"
        showGameOptions(key, title)
    }

    private fun showGameOptions(key: String, title: String) {
        val prefs = getSharedPreferences("gow_audio_video_" + key, MODE_PRIVATE)
        val buttonPrefs = getSharedPreferences("gow_audio_video", MODE_PRIVATE)
        val layoutPrefs = getSharedPreferences("psp_layout", MODE_PRIVATE)
        val root = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(14))
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xff151719.toInt(),0xff24272a.toInt(),0xff101214.toInt())
            ).apply { cornerRadius=dp(8).toFloat(); setStroke(dp(1),0xff59413e.toInt()) }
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
                setTextColor(0xffe0e3e4.toInt()); textSize=13f
                buttonTintList=android.content.res.ColorStateList.valueOf(0xffb33b32.toInt())
                setPadding(dp(3),dp(3),dp(3),dp(3))
            }
            root.addView(check)
            return check
        }
        val intro = toggle("Видеозаставка перед игрой", "introEnabled", true)
        val launchBackdrop = toggle("Фоновая заставка перед логотипом PSP (4 секунды)", "preLaunchSplashEnabled", true)
        val stretch = toggle("Заполнять весь экран", "stretch", true)
        val immersive = toggle("Скрывать системные панели", "immersive", true)
        val fps = toggle("Показывать FPS", "showFps", false)
        val hideLR = android.widget.CheckBox(this).apply {
            text = "Скрыть Перекат и Блок (L и R)"
            isChecked = buttonPrefs.getBoolean("hide_lr_buttons", false)
            setTextColor(0xffe0e3e4.toInt()); textSize=13f
            buttonTintList=android.content.res.ColorStateList.valueOf(0xffb33b32.toInt())
        }
        root.addView(hideLR)
        val controlsTitle = android.widget.TextView(this).apply {
            text = "01  /  ОТОБРАЖЕНИЕ КНОПОК"; textSize = 12f; letterSpacing=.12f
            setTextColor(0xffd05b4e.toInt()); setPadding(0,dp(13),0,dp(5))
            typeface=android.graphics.Typeface.create("sans-serif-condensed",android.graphics.Typeface.BOLD)
        }
        root.addView(controlsTitle)
        val controlNames = arrayOf("Аналоговый стик","D-pad ↑","D-pad ↓","D-pad ←","D-pad →","L — блок","R — уклон","△ — сильная атака","○ — захват","× — прыжок","□ — обычная атака","START","SELECT")
        val controlChecks = controlNames.mapIndexed { index, label ->
            android.widget.CheckBox(this).apply {
                text = label
                isChecked = buttonPrefs.getBoolean("show_control_" + index, true)
                setTextColor(0xffe0e3e4.toInt())
                textSize = 12f
                buttonTintList = android.content.res.ColorStateList.valueOf(0xffb94a40.toInt())
                setPadding(dp(3),dp(2),dp(3),dp(2))
                root.addView(this)
            }
        }
        val graphicsTitle = android.widget.TextView(this).apply {
            text = "02  /  ГРАФИКА"; textSize = 12f; letterSpacing=.12f
            setTextColor(0xffd05b4e.toInt()); setPadding(0,dp(13),0,dp(5))
            typeface=android.graphics.Typeface.create("sans-serif-condensed",android.graphics.Typeface.BOLD)
        }
        root.addView(graphicsTitle)
        val autoFrameskip = toggle("Автоматическая компенсация кадров", "autoFrameskip", true)
        val vsync = toggle("Синхронизация кадров", "vsync", true)
        val highQuality = toggle("Высокая точность цвета", "trueColor", true)
        val mipmaps = toggle("Mipmapping текстур", "mipmaps", false)
        val skipEffects = toggle("Пропуск тяжёлых буферных эффектов", "skipBufferEffects", true)
        val deposterize = toggle("Устранение артефактов текстур", "deposterize", false)
        val highDepth = toggle("Высокая точность глубины цвета", "highDepth", false)
        val hardwareTransform = toggle("Аппаратное преобразование вершин", "hardwareTransform", true)
        val softwareSkinning = toggle("Программная обработка скелетной анимации", "softwareSkinning", false)
        val resolutionLabel = android.widget.TextView(this).apply {
            text = "Разрешение рендеринга: " + prefs.getInt("resolution", 1).coerceIn(1,5) + "×"
            textSize = 12f; setTextColor(0xffe0e3e4.toInt()); setPadding(0,dp(8),0,0)
        }
        root.addView(resolutionLabel)
        val resolution = android.widget.SeekBar(this).apply {
            max = 4
            progress = (prefs.getInt("resolution", 1).coerceIn(1,5) - 1)
            progressTintList = android.content.res.ColorStateList.valueOf(0xffb94a40.toInt())
            thumbTintList = android.content.res.ColorStateList.valueOf(0xffd7dadd.toInt())
        }
        resolution.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seek: android.widget.SeekBar, value: Int, fromUser: Boolean) {
                resolutionLabel.text = "Разрешение рендеринга: ${value + 1}×"
            }
            override fun onStartTrackingTouch(seek: android.widget.SeekBar) {}
            override fun onStopTrackingTouch(seek: android.widget.SeekBar) {}
        })
        root.addView(resolution)
        // Extended PPSSPP graphics profile. These values are consumed by GameActivity
        // and written into the native PPSSPP INI on the next game start.
        val graphicsValues = linkedMapOf<String, Int>()
        fun graphicsChoice(keyName: String, label: String, maxValue: Int, labels: Array<String>, fallback: Int) {
            val initial = prefs.getInt(keyName, fallback).coerceIn(0, maxValue)
            val valueLabel = android.widget.TextView(this).apply {
                text = "$label: ${labels[initial]}"
                textSize = 12f; setTextColor(0xffe0e3e4.toInt())
                setPadding(0, dp(7), 0, dp(1))
            }
            root.addView(valueLabel)
            val bar = android.widget.SeekBar(this).apply {
                max = maxValue; progress = initial
                progressTintList = android.content.res.ColorStateList.valueOf(0xffb94a40.toInt())
                thumbTintList = android.content.res.ColorStateList.valueOf(0xffd7dadd.toInt())
            }
            bar.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seek: android.widget.SeekBar, value: Int, fromUser: Boolean) {
                    valueLabel.text = "$label: ${labels[value]}"
                    graphicsValues[keyName] = value
                }
                override fun onStartTrackingTouch(seek: android.widget.SeekBar) {}
                override fun onStopTrackingTouch(seek: android.widget.SeekBar) {}
            })
            graphicsValues[keyName] = initial
            root.addView(bar)
        }
        graphicsChoice("backend", "Графический API", 1, arrayOf("OpenGL", "Vulkan"), 1)
        graphicsChoice("hardwareResolution", "Аппаратный масштаб", 4,
            arrayOf("Авто", "По рендеру", "1× PSP", "2× PSP", "3× PSP"), 0)
        graphicsChoice("anisotropy", "Анизотропная фильтрация", 4,
            arrayOf("Выкл.", "2×", "4×", "8×", "16×"), 0)
        graphicsChoice("textureFilter", "Фильтрация текстур", 3,
            arrayOf("Авто", "Ближайшая", "Линейная", "Максимум"), 1)
        graphicsChoice("textureScale", "Масштабирование текстур", 3,
            arrayOf("Выкл.", "2×", "3×", "4×"), 0)
        graphicsChoice("textureType", "Алгоритм масштабирования", 2,
            arrayOf("xBRZ", "Hybrid", "Bicubic"), 0)
        graphicsChoice("msaa", "Сглаживание MSAA", 4,
            arrayOf("Выкл.", "2×", "4×", "8×", "16×"), 0)
        graphicsChoice("frameskip", "Пропуск кадров вручную", 4,
            arrayOf("Выкл.", "1", "2", "3", "4"), 0)
        graphicsChoice("buffer", "Буфер команд GPU", 2,
            arrayOf("Без буфера", "1 кадр", "2 кадра"), 1)
        graphicsChoice("volume", "Громкость игры", 10,
            arrayOf("0%", "10%", "20%", "30%", "40%", "50%", "60%", "70%", "80%", "90%", "100%"), 8)
        graphicsChoice("latency", "Задержка звука", 4,
            arrayOf("Минимальная", "Низкая", "Средняя", "Высокая", "Максимальная"), 2)

        val note = android.widget.TextView(this).apply {
            text = "Изменения графики применяются при следующем запуске игры. Раскладка кнопок, их размер и расположение редактируются во время игры через кнопку «МЕНЮ». Раскладка и прозрачность кнопок общие для обеих частей; остальные параметры сохраняются отдельно."
            textSize = 11f; setTextColor(0xff777777.toInt()); setPadding(0,dp(8),0,0)
        }
        root.addView(note)
        val settingsScroll = android.widget.ScrollView(this).apply { addView(root) }
        val settingsDialog = android.app.AlertDialog.Builder(this)
            .setTitle(if (org.ppsspp.ppsspp.BuildConfig.IS_AC) "ASSASSIN’S CREED  /  SETTINGS" else "GOD OF WAR  /  HQ SETTINGS")
            .setView(settingsScroll)
            .setPositiveButton("СОХРАНИТЬ") { _, _ ->
                prefs.edit()
                    .putBoolean("introEnabled", intro.isChecked)
                    .putBoolean("stretch", stretch.isChecked)
                    .putBoolean("immersive", immersive.isChecked)
                    .putBoolean("showFps", fps.isChecked)
                    .putBoolean("autoFrameskip", autoFrameskip.isChecked)
                    .putBoolean("vsync", vsync.isChecked)
                    .putBoolean("trueColor", highQuality.isChecked)
                    .putBoolean("mipmaps", mipmaps.isChecked)
                    .putBoolean("skipBufferEffects", skipEffects.isChecked)
                    .putBoolean("deposterize", deposterize.isChecked)
                    .putBoolean("highDepth", highDepth.isChecked)
                    .putBoolean("hardwareTransform", hardwareTransform.isChecked)
                    .putBoolean("softwareSkinning", softwareSkinning.isChecked)
                    .putInt("resolution", resolution.progress + 1)
                    .putInt("backend", graphicsValues["backend"] ?: 1)
                    .putInt("hardwareResolution", graphicsValues["hardwareResolution"] ?: 0)
                    .putInt("anisotropy", graphicsValues["anisotropy"] ?: 0)
                    .putInt("textureFilter", graphicsValues["textureFilter"] ?: 1)
                    .putInt("textureScale", graphicsValues["textureScale"] ?: 0)
                    .putInt("textureType", graphicsValues["textureType"] ?: 0)
                    .putInt("msaa", graphicsValues["msaa"] ?: 0)
                    .putInt("frameskip", graphicsValues["frameskip"] ?: 0)
                    .putInt("buffer", graphicsValues["buffer"] ?: 1)
                    .putInt("volume", graphicsValues["volume"] ?: 8)
                    .putInt("latency", graphicsValues["latency"] ?: 2)
                    .putBoolean("midrange_profile_v6", true)
                    .apply()
                val controlEdit = buttonPrefs.edit().putFloat("controls_opacity", (opacity.progress + 20) / 100f).putBoolean("hide_lr_buttons", hideLR.isChecked)
                controlChecks.forEachIndexed { index, check -> controlEdit.putBoolean("show_control_" + index, check.isChecked) }
                controlEdit.apply()
                layoutPrefs.edit().putBoolean("shared_game_layout", true).apply()
            }
            .setNegativeButton("ОТМЕНА", null)
            .create()
        settingsDialog.setOnShowListener {
            settingsDialog.window?.setBackgroundDrawable(android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xff101316.toInt(), 0xff25282a.toInt(), 0xff111416.toInt())
            ).apply { cornerRadius = dp(8).toFloat(); setStroke(dp(1), 0xff8b4038.toInt()) })
            settingsDialog.getButton(-1)?.apply {
                setTextColor(0xffffc2a0.toInt())
                backgroundTintList = android.content.res.ColorStateList.valueOf(0xff6e2925.toInt())
            }
            settingsDialog.getButton(-2)?.setTextColor(0xffb7bec2.toInt())
        }
        settingsDialog.show()
    }
    // Original, offline-drawn key art: cinematic Greek-warrior silhouettes,
    // ash, bronze architecture and restrained crimson lighting.
    private inner class CinematicBackdropDrawable : android.graphics.drawable.Drawable() {
        private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        override fun draw(canvas: android.graphics.Canvas) {
            val w=bounds.width().toFloat(); val h=bounds.height().toFloat()
            p.shader=android.graphics.LinearGradient(0f,0f,w,h, intArrayOf(0xff080a0d.toInt(),0xff24272a.toInt(),0xff08090b.toInt()),null,android.graphics.Shader.TileMode.CLAMP)
            canvas.drawRect(0f,0f,w,h,p); p.shader=null
            p.shader=android.graphics.RadialGradient(w*.69f,h*.40f,w*.55f,intArrayOf(0x66a52d25,0x223b1718,0x00000000),null,android.graphics.Shader.TileMode.CLAMP)
            canvas.drawRect(0f,0f,w,h,p);p.shader=null
            // distant ruined columns
            p.color=0x337e7770
            for(i in 0..5){val x=w*(.43f+i*.105f);canvas.drawRect(x,h*.17f,x+w*.018f,h*.79f,p);canvas.drawRect(x-w*.008f,h*.16f,x+w*.026f,h*.20f,p)}
            // warrior silhouette, deliberately abstract rather than a pasted logo
            val cx=w*.70f; val cy=h*.43f
            p.color=0xff111315.toInt()
            canvas.drawOval(cx-w*.105f,cy-h*.28f,cx+w*.10f,cy+h*.03f,p)
            val body=android.graphics.Path().apply{moveTo(cx-w*.12f,cy-h*.02f);lineTo(cx+w*.12f,cy-h*.02f);lineTo(cx+w*.22f,h*.92f);lineTo(cx-w*.20f,h*.92f);close()}
            canvas.drawPath(body,p)
            p.color=0xff202326.toInt()
            canvas.drawOval(cx-w*.09f,cy-h*.30f,cx+w*.08f,cy-h*.05f,p)
            p.color=0xff6e2927.toInt()
            val slash=android.graphics.Path().apply{moveTo(cx+w*.06f,cy-h*.22f);lineTo(cx+w*.22f,cy-h*.31f);lineTo(cx+w*.20f,cy-h*.08f);lineTo(cx+w*.10f,cy+h*.04f);close()}
            canvas.drawPath(slash,p)
            // ash flecks and embers
            for(i in 0..90){val x=((i*7919)%1000)/1000f*w;val y=((i*3571)%997)/997f*h;p.color=if(i%7==0)0x99b44a3e.toInt() else 0x557f8588;p.strokeWidth=if(i%7==0)2.2f else 1f;canvas.drawPoint(x,y,p)}
            p.color=0x997d2524.toInt();p.strokeWidth=h*.006f
            for(i in 0..4){val y=h*(.28f+i*.12f);canvas.drawLine(w*.02f,y,w*(.19f+i*.12f),y-h*.035f,p)}
            p.shader=android.graphics.LinearGradient(0f,0f,0f,h,0x00101010,0xee050608.toInt(),android.graphics.Shader.TileMode.CLAMP)
            canvas.drawRect(0f,0f,w,h,p);p.shader=null
        }
        override fun setAlpha(alpha:Int) {}
        override fun setColorFilter(colorFilter:android.graphics.ColorFilter?) {}
        @Deprecated("Deprecated in Java") override fun getOpacity()=android.graphics.PixelFormat.OPAQUE
    }

    private inner class CinematicArtView(context: android.content.Context, private val game:String, private val available:Boolean) : View(context) {
        private val p=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(canvas:android.graphics.Canvas) {
            super.onDraw(canvas);val w=width.toFloat();val h=height.toFloat()
            val ghost=game=="ghost"
            val base=if(ghost)0xff55585a.toInt() else 0xff51352f.toInt()
            p.shader=android.graphics.LinearGradient(0f,0f,w,h, intArrayOf(base,0xff17191c.toInt(),0xff08090b.toInt()),null,android.graphics.Shader.TileMode.CLAMP)
            canvas.drawRect(0f,0f,w,h,p);p.shader=null
            p.shader=android.graphics.RadialGradient(w*.53f,h*.35f,w*.7f,intArrayOf(if(ghost)0x668d9a9b else 0x77b34436,0x223c2827,0x00000000),null,android.graphics.Shader.TileMode.CLAMP)
            canvas.drawRect(0f,0f,w,h,p);p.shader=null
            // ruined temple ribs
            p.color=0x558d8881
            for(i in 0..4){val x=w*(.08f+i*.22f);canvas.drawRect(x,h*.03f,x+w*.025f,h*.86f,p);canvas.drawRect(x-w*.018f,h*.03f,x+w*.045f,h*.08f,p)}
            val cx=w*.52f;val cy=h*.34f
            // hood / helmet silhouette
            p.color=0xff111315.toInt()
            canvas.drawOval(cx-w*.20f,cy-h*.24f,cx+w*.18f,cy+h*.18f,p)
            val helm=android.graphics.Path().apply{moveTo(cx-w*.19f,cy-h*.04f);lineTo(cx-w*.12f,cy-h*.25f);lineTo(cx,cy-h*.34f);lineTo(cx+w*.15f,cy-h*.22f);lineTo(cx+w*.20f,cy+h*.04f);lineTo(cx+w*.06f,cy+h*.20f);lineTo(cx-w*.13f,cy+h*.16f);close()}
            p.color=if(ghost)0xff252a2d.toInt() else 0xff342522.toInt();canvas.drawPath(helm,p)
            p.color=if(ghost)0xffb5b9b7.toInt() else 0xffb54a3d.toInt()
            canvas.drawLine(cx-w*.10f,cy+h*.01f,cx+w*.12f,cy+h*.02f,p)
            // torso and shoulder plates
            p.color=0xff17191b.toInt()
            val torso=android.graphics.Path().apply{moveTo(cx-w*.18f,cy+h*.13f);lineTo(cx+w*.17f,cy+h*.13f);lineTo(cx+w*.30f,h*.92f);lineTo(cx-w*.29f,h*.92f);close()}
            canvas.drawPath(torso,p)
            p.color=if(ghost)0xff737a7b.toInt() else 0xff7d3930.toInt()
            canvas.drawOval(cx-w*.28f,cy+h*.10f,cx-w*.02f,cy+h*.34f,p);canvas.drawOval(cx+w*.02f,cy+h*.10f,cx+w*.28f,cy+h*.34f,p)
            // diagonal chained blades
            p.color=0xffc0a58a.toInt();p.strokeWidth=w*.018f
            canvas.drawLine(cx-w*.34f,cy+h*.22f,cx-w*.02f,h*.91f,p)
            canvas.drawLine(cx+w*.34f,cy+h*.22f,cx+w*.04f,h*.91f,p)
            p.color=0xff7c2925.toInt();p.strokeWidth=w*.012f
            for(i in 0..5){val x=((i*173)%100)/100f*w;val y=((i*293)%100)/100f*h;canvas.drawLine(x,y,x+w*.05f,y+h*.07f,p)}
            p.shader=android.graphics.LinearGradient(0f,0f,0f,h,0x00101010,0xf006080a.toInt(),android.graphics.Shader.TileMode.CLAMP)
            canvas.drawRect(0f,0f,w,h,p);p.shader=null
            if(!available){canvas.drawColor(0x667b8083)}
        }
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
            return if (org.ppsspp.ppsspp.BuildConfig.IS_AC) {
                when {
                    "assassins creed bloodlines" in name || "assassinscreedbloodlines" in name || "bloodlines" in name -> 0
                    "assassins creed" in name || "assassinscreed" in name -> 1
                    else -> 10
                }
            } else if ((org.ppsspp.ppsspp.BuildConfig.IS_DUO && collectionGame == "ghost") || org.ppsspp.ppsspp.BuildConfig.IS_GHOST) {
                when {
                    "ghost of sparta" in name || "ghostofsparta" in name || "ghost_sparta" in name -> 0
                    else -> 10
                }
            } else if (org.ppsspp.ppsspp.BuildConfig.IS_SOCOM) {
                when {
                    (collectionGame == "socom1" && ("fireteam bravo" in name || "socom" in name)) -> 0
                    (collectionGame == "socom2" && ("fireteam bravo 2" in name || "fireteambravo2" in name || "socom 2" in name)) -> 0
                    (collectionGame == "socom3" && ("fireteam bravo 3" in name || "fireteambravo3" in name || "socom 3" in name)) -> 0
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
                    if (org.ppsspp.ppsspp.BuildConfig.IS_DUO) playIntroThenContinue()
                    else if (org.ppsspp.ppsspp.BuildConfig.IS_SOCOM) showSocomLauncher()
                    else launchGame()
                } else {
                    Toast.makeText(this, "Не найден образ нужной игры. Выбери папку с ISO, CSO или PBP.", Toast.LENGTH_LONG).show()
                    if (org.ppsspp.ppsspp.BuildConfig.IS_AC) showAssassinsCreedLauncher()
                    else if (org.ppsspp.ppsspp.BuildConfig.IS_SOCOM) showSocomLauncher()
                    else showCollectionLauncher()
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
            if (!org.ppsspp.ppsspp.BuildConfig.IS_DUO && !org.ppsspp.ppsspp.BuildConfig.IS_SOCOM) finish()
        } catch (e: Exception) {
            launchStarted = false
            Toast.makeText(this, "Не удалось запустить игру: " + e.message, Toast.LENGTH_LONG).show()
            openFolderPicker()
        }
    }
}
