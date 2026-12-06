package com.gow.chains

import android.app.Activity
import android.os.Bundle
import android.content.Intent
import android.net.Uri
import android.view.View
import android.widget.FrameLayout
import android.widget.VideoView
import android.widget.Toast
import android.os.Handler
import android.os.Looper
import androidx.documentfile.provider.DocumentFile

class MainActivity : Activity() {
    private val pickFolder = 42
    private var selectedGame: Uri? = null
    private var launchStarted = false

    override fun onCreate(savedInstanceState: Bundle?) {
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        super.onCreate(savedInstanceState)
        window.decorView.systemUiVisibility =
            (View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
             View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE)

        selectedGame = getSharedPreferences("game", MODE_PRIVATE)
            .getString("uri", null)?.let { Uri.parse(it) }

        // The bundled intro is shared by both launcher editions.
        val introEnabled = getSharedPreferences("gow_audio_video", MODE_PRIVATE)
            .getBoolean("introEnabled", true)
        if (!introEnabled) {
            if (selectedGame != null) launchGame() else openFolderPicker()
        } else {
            playIntroThenContinue()
        }
    }

    private fun playIntroThenContinue() {
        val root = FrameLayout(this).apply { setBackgroundColor(android.graphics.Color.BLACK) }
        setContentView(root)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val video = android.view.TextureView(this)
        val handler = Handler(Looper.getMainLooper())
        var continued = false
        var surfaceReady = false
        var prepared = false
        var started = false
        var player: android.media.MediaPlayer? = null
        var videoSurface: android.view.Surface? = null
        lateinit var timeout: Runnable

        fun continueOnce() {
            if (continued || isFinishing || isDestroyed) return
            continued = true
            handler.removeCallbacks(timeout)
            try { player?.setOnCompletionListener(null); player?.setOnErrorListener(null); player?.stop() } catch (_: Exception) {}
            try { player?.reset(); player?.release() } catch (_: Exception) {}
            player = null
            try { videoSurface?.release() } catch (_: Exception) {}
            videoSurface = null
            window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (selectedGame != null) launchGame() else openFolderPicker()
        }

        fun startWhenReady() {
            if (!continued && surfaceReady && prepared && !started) {
                try {
                    player?.start()
                    started = true
                    android.util.Log.i("GameIntro", "Intro playback started")
                } catch (e: Exception) {
                    android.util.Log.e("GameIntro", "Unable to start intro playback", e)
                    continueOnce()
                }
            }
        }

        timeout = Runnable {
            android.util.Log.e("GameIntro", "Intro playback timed out")
            continueOnce()
        }
        handler.postDelayed(timeout, 60000L)

        video.surfaceTextureListener = object : android.view.TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(texture: android.graphics.SurfaceTexture, width: Int, height: Int) {
                if (continued) return
                try {
                    videoSurface = android.view.Surface(texture)
                    surfaceReady = true
                    player?.setSurface(videoSurface)
                    startWhenReady()
                } catch (e: Exception) {
                    android.util.Log.e("GameIntro", "Unable to attach TextureView surface", e)
                    continueOnce()
                }
            }
            override fun onSurfaceTextureSizeChanged(texture: android.graphics.SurfaceTexture, width: Int, height: Int) {}
            override fun onSurfaceTextureDestroyed(texture: android.graphics.SurfaceTexture): Boolean {
                surfaceReady = false
                try { videoSurface?.release() } catch (_: Exception) {}
                videoSurface = null
                return true
            }
            override fun onSurfaceTextureUpdated(texture: android.graphics.SurfaceTexture) {}
        }
        root.addView(video, FrameLayout.LayoutParams(-1, -1))

        try {
            val file = java.io.File(cacheDir, "launcher_intro.mp4")
            assets.open("intro.mp4").use { input -> file.outputStream().use { output -> input.copyTo(output) } }
            if (!file.isFile || file.length() < 1024L) {
                android.util.Log.e("GameIntro", "Bundled intro.mp4 is missing or empty")
                continueOnce()
                return
            }
            val media = android.media.MediaPlayer()
            player = media
            media.setOnPreparedListener { mp ->
                prepared = true
                android.util.Log.i("GameIntro", "Intro prepared: ${mp.videoWidth}x${mp.videoHeight}, ${mp.duration}ms")
                startWhenReady()
            }
            media.setOnCompletionListener { continueOnce() }
            media.setOnErrorListener { _, what, extra ->
                android.util.Log.e("GameIntro", "MediaPlayer error: $what/$extra")
                continueOnce()
                true
            }
            media.setOnInfoListener { _, what, extra ->
                android.util.Log.i("GameIntro", "MediaPlayer info: $what/$extra")
                false
            }
            media.setDataSource(file.absolutePath)
            media.isLooping = false
            media.setVolume(1f, 1f)
            media.prepareAsync()
        } catch (e: Exception) {
            android.util.Log.e("GameIntro", "Unable to initialize bundled intro", e)
            continueOnce()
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
