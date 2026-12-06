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
        val root = android.widget.LinearLayout(this)
        root.orientation = android.widget.LinearLayout.VERTICAL
        root.setPadding(dp(12), dp(12), dp(12), dp(12))
        root.setBackgroundColor(0xff21150f.toInt())
        val title = android.widget.TextView(this)
        title.text = "GOD OF WAR"; title.textSize = 28f; title.gravity = android.view.Gravity.CENTER; title.setTextColor(0xffffd18a.toInt())
        root.addView(title, android.widget.LinearLayout.LayoutParams(-1, dp(54)))
        val row = android.widget.LinearLayout(this); row.orientation = android.widget.LinearLayout.HORIZONTAL
        root.addView(row, android.widget.LinearLayout.LayoutParams(-1, 0, 1f))
        fun addGame(key: String, edition: String) {
            val col = android.widget.LinearLayout(this); col.orientation = android.widget.LinearLayout.VERTICAL; col.gravity = android.view.Gravity.CENTER; col.setPadding(dp(6),dp(6),dp(6),dp(6)); col.setBackgroundColor(0xff493126.toInt())
            row.addView(col, android.widget.LinearLayout.LayoutParams(0,-1,1f))
            val name = android.widget.TextView(this); name.text = "GOD OF WAR\\n" + edition; name.textSize = 18f; name.gravity = android.view.Gravity.CENTER; name.setTextColor(0xffffd18a.toInt())
            col.addView(name, android.widget.LinearLayout.LayoutParams(-1,dp(100)))
            val play = android.widget.Button(this); play.text = "Играть"; col.addView(play, android.widget.LinearLayout.LayoutParams(-1,dp(58)))
            play.setOnClickListener { collectionGame = key; selectedGame = getSharedPreferences("game",MODE_PRIVATE).getString("uri_"+key,null)?.let { Uri.parse(it) }; if (selectedGame != null) { getSharedPreferences("game",MODE_PRIVATE).edit().putString("selected_game",key).apply(); playIntroThenContinue() } else openFolderPicker() }
            val choose = android.widget.Button(this); choose.text = "Указать образ игры"; col.addView(choose, android.widget.LinearLayout.LayoutParams(-1,dp(50)))
            choose.setOnClickListener { collectionGame = key; openFolderPicker() }
        }
        addGame("ghost", "GHOST OF SPARTA")
        row.addView(android.view.View(this).apply { setBackgroundColor(0xffd4142b.toInt()) }, android.widget.LinearLayout.LayoutParams(dp(5),-1))
        addGame("chains", "CHAINS OF OLYMPUS")
        val options = android.widget.Button(this); options.text = "ОПЦИИ"; root.addView(options, android.widget.LinearLayout.LayoutParams(-1,dp(48)))
        options.setOnClickListener { android.app.AlertDialog.Builder(this).setTitle("ОПЦИИ").setItems(arrayOf("Chains of Olympus","Ghost of Sparta")) { _, which -> val key = if (which == 0) "chains" else "ghost"; val p = getSharedPreferences("gow_audio_video_"+key,MODE_PRIVATE); val seek = android.widget.SeekBar(this); seek.max=80; seek.progress=(p.getFloat("controls_opacity",.82f)*100).toInt()-20; android.app.AlertDialog.Builder(this).setTitle("Прозрачность кнопок").setView(seek).setPositiveButton("СОХРАНИТЬ") { _, _ -> p.edit().putFloat("controls_opacity",(seek.progress+20)/100f).apply() }.setNegativeButton("ОТМЕНА",null).show() }.setNegativeButton("ЗАКРЫТЬ",null).show() }
        setContentView(root)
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
