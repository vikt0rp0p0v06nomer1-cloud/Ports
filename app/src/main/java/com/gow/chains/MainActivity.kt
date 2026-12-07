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
    private fun playLauncherTap() {
        // Launcher-only feedback; gameplay rendering and audio are untouched.
        window.decorView.playSoundEffect(android.view.SoundEffectConstants.CLICK)
    }
    private fun showCollectionLauncher() {
        val saved=getSharedPreferences("game",MODE_PRIVATE)
        val root=android.widget.LinearLayout(this).apply{orientation=android.widget.LinearLayout.VERTICAL;setPadding(dp(20),dp(10),dp(20),dp(10));background=android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR,intArrayOf(0xff080a0c.toInt(),0xff272b2e.toInt(),0xff090b0d.toInt()))}
        val top=android.widget.LinearLayout(this).apply{orientation=android.widget.LinearLayout.HORIZONTAL;gravity=android.view.Gravity.CENTER_VERTICAL}
        top.addView(android.widget.TextView(this).apply{text="GOD OF WAR  /  PSP COLLECTION";textSize=17f;letterSpacing=.12f;setTextColor(0xffe5e8ea.toInt());typeface=android.graphics.Typeface.create("sans-serif-condensed",android.graphics.Typeface.BOLD)},android.widget.LinearLayout.LayoutParams(0,dp(44),1f))
        fun icon(g:String,action:()->Unit)=android.widget.TextView(this).apply{text=g;textSize=22f;gravity=android.view.Gravity.CENTER;setTextColor(0xffd9dfe2.toInt());background=android.graphics.drawable.GradientDrawable().apply{shape=android.graphics.drawable.GradientDrawable.OVAL;setColor(0x332c3338);setStroke(dp(1),0xff596167.toInt())};setOnClickListener{playLauncherTap();action()}}
        top.addView(icon("⚙"){showCollectionOptions()},android.widget.LinearLayout.LayoutParams(dp(42),dp(42)).apply{leftMargin=dp(8)})
        top.addView(icon("➤"){try{startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://t.me/portistarihigr")))}catch(_:Exception){}},android.widget.LinearLayout.LayoutParams(dp(42),dp(42)).apply{leftMargin=dp(8)})
        root.addView(top)
        root.addView(android.widget.TextView(this).apply{text="SELECT YOUR GAME";textSize=10f;letterSpacing=.24f;setTextColor(0xffaeb6bb.toInt());setPadding(dp(2),dp(8),0,dp(5))})
        val scroll=android.widget.HorizontalScrollView(this).apply{isHorizontalScrollBarEnabled=false;overScrollMode=View.OVER_SCROLL_NEVER}
        val row=android.widget.LinearLayout(this).apply{orientation=android.widget.LinearLayout.HORIZONTAL}
        scroll.addView(row,android.widget.HorizontalScrollView.LayoutParams(-2,-1));root.addView(scroll,android.widget.LinearLayout.LayoutParams(-1,0,1f))
        fun bg(ok:Boolean)=android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR,if(ok)intArrayOf(0xff55595b.toInt(),0xff1b2023.toInt(),0xff090b0d.toInt()) else intArrayOf(0xff373b3d.toInt(),0xff24282a.toInt(),0xff171a1c.toInt())).apply{cornerRadius=dp(3).toFloat();setStroke(dp(1),if(ok)0xffaab4ba.toInt() else 0xff596166.toInt())}
        fun addGame(key:String,label:String){
            val uri=saved.getString("uri_"+key,null);val ok=!uri.isNullOrBlank() && runCatching { DocumentFile.fromSingleUri(this, Uri.parse(uri))?.exists() == true }.getOrDefault(false)
            val card=android.widget.LinearLayout(this).apply{orientation=android.widget.LinearLayout.VERTICAL;setPadding(dp(13),dp(12),dp(13),dp(12));background=bg(ok);alpha=if(ok)1f else .62f}
            row.addView(card,android.widget.LinearLayout.LayoutParams(dp(248),-1).apply{rightMargin=dp(12)})
            val art=android.widget.FrameLayout(this).apply{setBackgroundColor(if(key=="ghost")0xff34383a.toInt() else 0xff493b35.toInt())}
            card.addView(art,android.widget.LinearLayout.LayoutParams(-1,0,1f))
            art.addView(android.widget.TextView(this).apply{text="GOD OF WAR";gravity=android.view.Gravity.CENTER;textSize=28f;setTextColor(if(ok)0xfff1eeee.toInt() else 0xff9a9fa2.toInt());typeface=android.graphics.Typeface.create("serif",android.graphics.Typeface.BOLD);setShadowLayer(dp(5).toFloat(),0f,dp(2).toFloat(),android.graphics.Color.BLACK)},android.widget.FrameLayout.LayoutParams(-1,-1))
            card.addView(android.widget.TextView(this).apply{text=label;textSize=10f;letterSpacing=.12f;setTextColor(0xffd6dadd.toInt());setPadding(0,dp(9),0,dp(6))})
            card.addView(android.widget.TextView(this).apply{text=if(ok)"ГОТОВО К ЗАПУСКУ" else "НЕДОСТАТОЧНО ФАЙЛОВ ДЛЯ ЗАПУСКА ИГРЫ, УСТАНОВИТЕ ИГРУ ИЛИ DLC";textSize=9f;minHeight=dp(34);setTextColor(if(ok)0xffb8c8b7.toInt() else 0xffb4b8ba.toInt())})
            val play=android.widget.Button(this).apply{text=if(ok)"ИГРАТЬ" else "УСТАНОВИТЬ ИГРУ / DLC";isAllCaps=false;textSize=12f;setTextColor(0xfff1f3f4.toInt());background=android.graphics.drawable.GradientDrawable().apply{setColor(0xff30373b.toInt());setStroke(dp(1),0xff7c898f.toInt());cornerRadius=dp(2).toFloat()}}
            card.addView(play,android.widget.LinearLayout.LayoutParams(-1,dp(42)))
            play.setOnClickListener{playLauncherTap();collectionGame=key;selectedGame=uri?.let{Uri.parse(it)};saved.edit().putString("selected_game",key).apply();if(selectedGame==null)android.app.AlertDialog.Builder(this).setTitle("ИГРА НЕ НАЙДЕНА").setMessage("Для запуска нужно установить игру или DLC. Укажите папку с ISO, CSO или PBP.").setPositiveButton("ВЫБРАТЬ ПАПКУ"){_,_->openFolderPicker()}.setNegativeButton("ОТМЕНА",null).show() else playIntroThenContinue()}
            card.setOnClickListener{play.performClick()}
        }
        addGame("chains","CHAINS OF OLYMPUS");addGame("ghost","GHOST OF SPARTA")
        val soon=android.widget.LinearLayout(this).apply{orientation=android.widget.LinearLayout.VERTICAL;gravity=android.view.Gravity.CENTER;setPadding(dp(13),dp(12),dp(13),dp(12));background=bg(false);alpha=.48f}
        row.addView(soon,android.widget.LinearLayout.LayoutParams(dp(248),-1))
        soon.addView(android.widget.TextView(this).apply{text="GOD OF WAR";gravity=android.view.Gravity.CENTER;textSize=25f;setTextColor(0xff989ea1.toInt());typeface=android.graphics.Typeface.create("serif",android.graphics.Typeface.BOLD)},android.widget.LinearLayout.LayoutParams(-1,0,1f))
        soon.addView(android.widget.TextView(this).apply{text="COMING SOON";gravity=android.view.Gravity.CENTER;textSize=12f;letterSpacing=.2f;setTextColor(0xffc0c5c7.toInt())},android.widget.LinearLayout.LayoutParams(-1,dp(30)))
        soon.addView(android.widget.TextView(this).apply{text="GOD OF WAR PS2 COLLECTION";gravity=android.view.Gravity.CENTER;textSize=9f;setTextColor(0xff999fa2.toInt())},android.widget.LinearLayout.LayoutParams(-1,dp(22)))
        root.addView(android.widget.TextView(this).apply{text="GOD OF WAR PSP COLLECTION  •  OFFLINE GAME LIBRARY";setTextColor(0xff7f898e.toInt());textSize=9f;letterSpacing=.12f;gravity=android.view.Gravity.CENTER_VERTICAL},android.widget.LinearLayout.LayoutParams(-1,dp(28)))
        setContentView(root)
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
        val controlsTitle = android.widget.TextView(this).apply {
            text = "ОТОБРАЖЕНИЕ КНОПОК"; textSize = 12f
            setTextColor(0xff9a252b.toInt()); setPadding(0,dp(10),0,dp(3))
        }
        root.addView(controlsTitle)
        val controlNames = arrayOf("Аналоговый стик","D-pad ↑","D-pad ↓","D-pad ←","D-pad →","L — блок","R — уклон","△ — сильная атака","○ — захват","× — прыжок","□ — обычная атака","START","SELECT")
        val controlChecks = controlNames.mapIndexed { index, label ->
            android.widget.CheckBox(this).apply {
                text = label; isChecked = buttonPrefs.getBoolean("show_control_" + index, true)
                root.addView(this)
            }
        }
        val graphicsTitle = android.widget.TextView(this).apply {
            text = "ГРАФИКА"; textSize = 12f
            setTextColor(0xff9a252b.toInt()); setPadding(0,dp(10),0,dp(3))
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
        val resolutionLabel = android.widget.TextView(this).apply { text = "Разрешение рендеринга"; textSize = 12f }
        root.addView(resolutionLabel)
        val resolution = android.widget.SeekBar(this).apply { max = 3; progress = prefs.getInt("resolution", 1).coerceIn(0,3) }
        root.addView(resolution)
        val note = android.widget.TextView(this).apply {
            text = "Раскладка кнопок, их размер и расположение редактируются во время игры через кнопку «МЕНЮ». Раскладка и прозрачность кнопок общие для обеих частей; остальные параметры сохраняются отдельно."
            textSize = 11f; setTextColor(0xff777777.toInt()); setPadding(0,dp(8),0,0)
        }
        root.addView(note)
        val settingsScroll = android.widget.ScrollView(this).apply { addView(root) }
        android.app.AlertDialog.Builder(this)
            .setTitle("НАСТРОЙКИ • " + title.uppercase())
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
                    .putInt("resolution", resolution.progress)
                    .putBoolean("midrange_profile_v6", true)
                    .apply()
                val controlEdit = buttonPrefs.edit().putFloat("controls_opacity", (opacity.progress + 20) / 100f).putBoolean("hide_lr_buttons", hideLR.isChecked)
                controlChecks.forEachIndexed { index, check -> controlEdit.putBoolean("show_control_" + index, check.isChecked) }
                controlEdit.apply()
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
                    Toast.makeText(this, "Недостаточно файлов для запуска игры. Установите игру или DLC.", Toast.LENGTH_LONG).show()
                    showCollectionLauncher()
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
