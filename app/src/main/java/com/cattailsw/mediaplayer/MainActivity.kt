package com.cattailsw.mediaplayer

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.WindowManager
import androidx.fragment.app.FragmentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import com.cattailsw.mediaplayer.ui.theme.CMediaPlayerTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : FragmentActivity() {
    private val display: MainViewModel by viewModels()
    private val smb: SmbBrowser by viewModels()
    private val library: NetworkLibrary by viewModels()
    private val playback: ExoHolderVM by viewModels()
    private lateinit var castTv: CastTv
    private var title by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        castTv = CastTv(this, playback) { display.picture }
        val castLaunch = savedInstanceState == null && castTv.consume(intent)
        if (playback.media == null && !castLaunch) {
            val uri = savedInstanceState?.getString("uri")?.toUri()
            if (uri != null && uri.scheme != "cmedia") {
                open(uri, savedInstanceState.getBoolean("external"), savedInstanceState.getBoolean("demo"),
                    savedInstanceState.getLong("position"), savedInstanceState.getBoolean("play"),
                    dlna = if (savedInstanceState.getBoolean("dlna")) DlnaHints(
                        savedInstanceState.getLong("serverSize").takeIf { it > 0 },
                        savedInstanceState.getLong("serverRate").takeIf { it > 0 },
                        savedInstanceState.getString("serverMime")
                    ) else null)
            } else if (savedInstanceState == null) {
                openExternal(intent)
            }
        } else {
            playback.media?.let { readName(it.uri) }
        }

        setContent {
            CMediaPlayerTheme {
                val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
                    if (it != null) open(it)
                }
                DisposableEffect(playback.playing) {
                    if (playback.playing) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
                }
                MainNavigation(
                    library = library, smb = smb,
                    onSmb = { item -> title = null; playback.open(item, display.picture) },
                    onStream = { open(it.url.toUri(), streamName = it.title, dlna = it.dlna) },
                    playback = playback, picture = display.picture, lastCrt = display.lastCrt, name = title,
                    onChange = { display.change(it); playback.applyPicture(display.picture) },
                    onOpen = { picker.launch(arrayOf("video/*", "audio/*")) },
                    onDemo = { open("android.resource://$packageName/${R.raw.night_train}".toUri(), demo = true) },
                    onExit = {
                        val external = playback.media?.external == true
                        playback.close()
                        if (external) finish()
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (!castTv.consume(intent)) openExternal(intent)
    }

    private fun openExternal(intent: Intent) {
        val uri = intent.data ?: return
        if (intent.action == Intent.ACTION_VIEW && uri.scheme in setOf("content", "file", "http", "https")) {
            open(uri, external = true)
        }
    }

    private fun open(uri: Uri, external: Boolean = false, demo: Boolean = false,
                     position: Long = 0L, play: Boolean = true, streamName: String? = null,
                     dlna: DlnaHints? = null) {
        title = null
        val item = Playback(uri, if (demo) "Night train" else streamName ?: "Now playing", external, demo, dlna = dlna)
        playback.open(item, display.picture, position, play)
        readName(uri)
    }

    private fun readName(uri: Uri) {
        if (uri.scheme != "content") return
        lifecycleScope.launch {
            val details = withContext(Dispatchers.IO) {
                runCatching {
                    val fields = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
                    contentResolver.query(uri, fields, null, null, null)?.use { cursor ->
                        if (!cursor.moveToFirst()) return@use null
                        val name = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val size = cursor.getColumnIndex(OpenableColumns.SIZE)
                        val bytes = if (size < 0 || cursor.isNull(size)) null
                            else cursor.getString(size)?.toLongOrNull()?.takeIf { it > 0 }
                        (if (name < 0) null else cursor.getString(name)) to bytes
                    }
                }.getOrNull()
            }
            if (playback.media?.uri == uri) {
                title = details?.first
                playback.probe?.documentLength = details?.second
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        playback.media?.takeIf { it.source == null }?.let {
            it.dlna?.let { hints ->
                outState.putBoolean("dlna", true)
                hints.mime?.let { value -> outState.putString("serverMime", value) }
                hints.sizeBytes?.let { size -> outState.putLong("serverSize", size) }
                hints.bitrateBps?.let { rate -> outState.putLong("serverRate", rate) }
            }
            outState.putString("uri", it.uri.toString())
            outState.putBoolean("external", it.external)
            outState.putBoolean("demo", it.demo)
            outState.putLong("position", playback.player?.currentPosition ?: 0L)
            outState.putBoolean("play", playback.shouldPlay)
        }
        super.onSaveInstanceState(outState)
    }

    override fun onStart() {
        super.onStart()
        castTv.start()
        playback.foreground()
    }

    override fun onStop() {
        castTv.stop()
        if (!isChangingConfigurations) playback.background()
        super.onStop()
    }

    override fun onDestroy() {
        castTv.destroy()
        super.onDestroy()
    }
}
