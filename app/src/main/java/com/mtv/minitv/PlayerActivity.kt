package com.mtv.minitv

import android.content.pm.ActivityInfo
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView

class PlayerActivity : AppCompatActivity() {

    private var player: ExoPlayer? = null
    private lateinit var playerView: PlayerView
    private lateinit var serverContainer: LinearLayout
    private var isScreenLocked = false
    private var currentResizeModeIndex = 0

    // LibVLC Audio Engine Helper Instance
    private var vlcAudioPlayer: VlcAudioPlayer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        hideSystemUI()

        setContentView(R.layout.activity_player)

        playerView = findViewById(R.id.playerView)
        serverContainer = findViewById(R.id.serverContainer)

        // VLC Audio Engine Initialize
        vlcAudioPlayer = VlcAudioPlayer(this)

        val channel = intent.getSerializableExtra("CHANNEL_DATA") as? Channel
        if (channel != null && channel.serverList.isNotEmpty()) {
            setupServerButtons(channel.serverList)
            initializePlayer()
            playStream(channel.serverList[0])
        } else {
            Toast.makeText(this, "No stream available for this channel", Toast.LENGTH_SHORT).show()
            finish()
        }

        setupControls()
    }

    private fun setupServerButtons(servers: List<String>) {
        serverContainer.removeAllViews()
        servers.forEachIndexed { index, url ->
            val btn = Button(this).apply {
                text = "Server ${index + 1}"
                textSize = 12f
                setTextColor(Color.WHITE)

                // Rounded transparent background set karein
                background = ContextCompat.getDrawable(
                    this@PlayerActivity,
                    if (index == 0) R.drawable.bg_server_selected else R.drawable.bg_server_unselected
                )
                setPadding(32, 12, 32, 12)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(10, 0, 10, 0) }

                setOnClickListener {
                    // Sabhi buttons ko unselected transparent karein
                    for (i in 0 until serverContainer.childCount) {
                        serverContainer.getChildAt(i).background = ContextCompat.getDrawable(
                            this@PlayerActivity,
                            R.drawable.bg_server_unselected
                        )
                    }
                    // Clicked button ko highlight karein
                    background = ContextCompat.getDrawable(
                        this@PlayerActivity,
                        R.drawable.bg_server_selected
                    )
                    playStream(url)
                }
            }
            serverContainer.addView(btn)
        }
    }

    private fun initializePlayer() {
        val httpDataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36")
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15000)
            .setReadTimeoutMs(15000)

        val mediaSourceFactory = DefaultMediaSourceFactory(httpDataSourceFactory)

        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .build()
            .also { exoPlayer ->
                playerView.player = exoPlayer

                // ExoPlayer ka audio mute karein taaki sirf LibVLC ki aawaz aaye
                exoPlayer.volume = 0f

                exoPlayer.addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        Toast.makeText(
                            this@PlayerActivity,
                            "Server offline or stream format unsupported. Try another server.",
                            Toast.LENGTH_SHORT
                        ).show()
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (playbackState == Player.STATE_READY) {
                            findViewById<ImageView>(R.id.btnPlayPause).setImageResource(android.R.drawable.ic_media_pause)
                        }
                    }
                })
            }
    }

    private fun playStream(url: String) {
        // 1. ExoPlayer par Video chalayein
        player?.let { exoPlayer ->
            exoPlayer.stop()
            exoPlayer.clearMediaItems()

            val mediaItem = MediaItem.Builder()
                .setUri(Uri.parse(url))
                .setMimeType(if (url.contains(".m3u8")) MimeTypes.APPLICATION_M3U8 else null)
                .build()

            exoPlayer.setMediaItem(mediaItem)
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
        }

        // 2. Parallel mein LibVLC se Audio chalayein
        vlcAudioPlayer?.playAudio(url)
    }

    private fun setupControls() {
        findViewById<ImageView>(R.id.btnBack).setOnClickListener { finish() }

        val btnPlayPause = findViewById<ImageView>(R.id.btnPlayPause)
        btnPlayPause.setOnClickListener {
            player?.let {
                if (it.isPlaying) {
                    it.pause()
                    vlcAudioPlayer?.pause()
                    btnPlayPause.setImageResource(android.R.drawable.ic_media_play)
                } else {
                    it.play()
                    vlcAudioPlayer?.resume()
                    btnPlayPause.setImageResource(android.R.drawable.ic_media_pause)
                }
            }
        }

        val topOverlay = findViewById<View>(R.id.topOverlay)
        val bottomControls = findViewById<View>(R.id.bottomControls)
        val btnLock = findViewById<ImageView>(R.id.btnLock)

        btnLock.setOnClickListener {
            isScreenLocked = !isScreenLocked
            if (isScreenLocked) {
                topOverlay.visibility = View.GONE
                bottomControls.visibility = View.GONE
                Toast.makeText(this, "Screen Locked. Tap to unlock.", Toast.LENGTH_SHORT).show()
            }
        }

        playerView.setOnClickListener {
            if (isScreenLocked) {
                isScreenLocked = false
                topOverlay.visibility = View.VISIBLE
                bottomControls.visibility = View.VISIBLE
            }
        }

        val resizeModes = intArrayOf(
            AspectRatioFrameLayout.RESIZE_MODE_FIT,
            AspectRatioFrameLayout.RESIZE_MODE_FILL,
            AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        )
        findViewById<ImageView>(R.id.btnAspectRatio).setOnClickListener {
            currentResizeModeIndex = (currentResizeModeIndex + 1) % resizeModes.size
            playerView.resizeMode = resizeModes[currentResizeModeIndex]
            Toast.makeText(
                this,
                when (currentResizeModeIndex) {
                    0 -> "Fit to Screen"
                    1 -> "Stretch Fill"
                    else -> "Zoom / Crop"
                },
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun hideSystemUI() {
        val windowInsetsController = WindowCompat.getInsetsController(window, window.decorView)
        windowInsetsController.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        windowInsetsController.hide(WindowInsetsCompat.Type.systemBars())
    }

    override fun onPause() {
        super.onPause()
        player?.pause()
        vlcAudioPlayer?.pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        player?.release()
        player = null
        vlcAudioPlayer?.release()
        vlcAudioPlayer = null
    }
}