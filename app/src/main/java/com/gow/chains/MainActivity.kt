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
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        window.decorView.systemUiVisibility =
            (View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
             View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE)

        selectedGame = getSharedPreferences("game", MODE_PRIVATE)
            .getString("uri", null)?.let { Uri.parse(it) }

        // The bundled intro is shared by both launcher editions.
        val introEnabled = getSharedPreferences("gow_audio_video", MODE_PRIVATE)
            .getBoolean("introEnabled", !org.ppsspp.ppsspp.BuildConfig.IS_COD)
        if (!introEnabled) {
            if (selectedGame != null) launchGame() else openFolderPicker()
        } else {
            playIntroThenContinue()
        }
    }

    // Render the bundled intro through a hardware-accelerated TextureView.
    // Unlike VideoView/SurfaceView, TextureView is composited in the normal view
    // hierarchy, avoiding black video layers on devices with problematic SurfaceView overlays.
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

        window.setFlags(
            android.view.WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            android.view.WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
        )
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val texture = android.view.TextureView(this).apply {
            isOpaque = false
            setBackgroundColor(android.graphics.Color.BLACK)
        }
        val root = FrameLayout(this).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            addView(texture, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ))
        }

        var continued = false
        var firstFrameRendered = false
        var player: MediaPlayer? = null
        var outputSurface: android.view.Surface? = null
        val handler = Handler(Looper.getMainLooper())

        fun releasePlayer() {
            val active = player
            player = null
            try { active?.setSurface(null) } catch (_: Exception) {}
            try { active?.stop() } catch (_: Exception) {}
            try { active?.reset() } catch (_: Exception) {}
            try { active?.release() } catch (_: Exception) {}
            val surface = outputSurface
            outputSurface = null
            try { surface?.release() } catch (_: Exception) {}
        }

        fun finishIntro() {
            if (continued || isFinishing || isDestroyed) return
            continued = true
            handler.removeCallbacksAndMessages(null)
            releasePlayer()
            window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            continueAfterIntro()
        }

        texture.surfaceTextureListener = object : android.view.TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: android.graphics.SurfaceTexture, width: Int, height: Int) {
                if (continued || isFinishing || isDestroyed) return
                try {
                    st.setDefaultBufferSize(width.coerceAtLeast(1), height.coerceAtLeast(1))
                    val surface = android.view.Surface(st)
                    outputSurface = surface
                    val mp = MediaPlayer()
                    player = mp
                    mp.setOnPreparedListener { prepared ->
                        if (continued || isFinishing || isDestroyed) return@setOnPreparedListener
                        try {
                            prepared.setVolume(1.0f, 1.0f)
                            prepared.start()
                        } catch (_: Exception) {
                            finishIntro()
                        }
                    }
                    mp.setOnInfoListener { _, what, _ ->
                        if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                            firstFrameRendered = true
                            handler.removeCallbacksAndMessages(null)
                        }
                        true
                    }
                    mp.setOnCompletionListener { finishIntro() }
                    mp.setOnErrorListener { _, _, _ ->
                        finishIntro()
                        true
                    }
                    mp.setDataSource(introFile.absolutePath)
                    mp.setSurface(surface)
                    mp.isLooping = false
                    mp.prepareAsync()
                } catch (_: Exception) {
                    finishIntro()
                }
            }

            override fun onSurfaceTextureSizeChanged(st: android.graphics.SurfaceTexture, width: Int, height: Int) {
                if (!continued && width > 0 && height > 0) {
                    try { st.setDefaultBufferSize(width, height) } catch (_: Exception) {}
                }
            }

            override fun onSurfaceTextureDestroyed(st: android.graphics.SurfaceTexture): Boolean {
                if (!continued) {
                    handler.removeCallbacksAndMessages(null)
                    releasePlayer()
                }
                return true
            }

            override fun onSurfaceTextureUpdated(st: android.graphics.SurfaceTexture) {
                if (!firstFrameRendered && !continued) {
                    firstFrameRendered = true
                    handler.removeCallbacksAndMessages(null)
                }
            }
        }

        setContentView(root)

        // Never leave a black screen: if the decoder starts audio but produces no
        // visible frame, skip the intro and continue to the game selection screen.
        handler.postDelayed({ if (!firstFrameRendered) finishIntro() }, 6000L)
        handler.postDelayed({ finishIntro() }, 20000L)
    }

    private fun continueAfterIntro() {
        if (selectedGame != null) launchGame() else openFolderPicker()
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
            return if (org.ppsspp.ppsspp.BuildConfig.IS_COD) {
                when {
                    "roads to victory" in name || "roadstovictory" in name -> 0
                    "call of duty" in name || "callofduty" in name -> 1
                    else -> 10
                }
            } else {
                when {
                    "chains of olympus" in name || "chainsof olympus" in name -> 0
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
                        .putString("tree_uri", treeUri.toString())
                        .putString("uri", gameUri.toString()).apply()
                    launchGame()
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
            putExtra(org.ppsspp.ppsspp.PpssppActivity.ARGS_EXTRA_KEY, "--memstick=${pspData.absolutePath}")
            clipData = android.content.ClipData.newRawUri("PSP game image", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        try {
            startActivity(intent)
            finish()
        } catch (e: Exception) {
            launchStarted = false
            Toast.makeText(this, "Не удалось запустить игру: " + e.message, Toast.LENGTH_LONG).show()
            openFolderPicker()
        }
    }
}
