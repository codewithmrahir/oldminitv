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
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView

class PlayerActivity : AppCompatActivity() {

    private var player: ExoPlayer? = null
    private lateinit var playerView: PlayerView
    private lateinit var serverContainer: LinearLayout
    private var isScreenLocked = false
    private var currentResizeModeIndex = 0

    private var currentChannel: Channel? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        hideSystemUI()

        setContentView(R.layout.activity_player)

        playerView = findViewById(R.id.playerView)
        serverContainer = findViewById(R.id.serverContainer)

        val channel = intent.getSerializableExtra("CHANNEL_DATA") as? Channel
        currentChannel = channel
        val servers = channel?.let {
            if (it.servers.isNotEmpty()) it.servers else it.serverList.map { url -> StreamServer(url = url) }
        }.orEmpty()

        if (servers.isNotEmpty()) {
            setupServerButtons(servers)
            initializePlayer()
            playStream(servers[0])
        } else {
            Toast.makeText(this, "No stream available for this channel", Toast.LENGTH_SHORT).show()
            finish()
        }

        setupControls()
    }

    private fun setupServerButtons(servers: List<StreamServer>) {
        serverContainer.removeAllViews()
        servers.forEachIndexed { index, server ->
            val btn = Button(this).apply {
                text = server.label.ifBlank { "Server ${index + 1}" }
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
                    playStream(server)
                }
            }
            serverContainer.addView(btn)
        }
    }

    @OptIn(UnstableApi::class)
    private fun initializePlayer() {
        val trackSelector = DefaultTrackSelector(this)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(15_000, 50_000, 2_500, 5_000)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        player = ExoPlayer.Builder(this)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .build()
            .also { exoPlayer ->
                playerView.player = exoPlayer
                exoPlayer.volume = 1.0f
                exoPlayer.setWakeMode(C.WAKE_MODE_NETWORK)
                exoPlayer.setHandleAudioBecomingNoisy(true)

                exoPlayer.addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                            exoPlayer.seekToDefaultPosition()
                            exoPlayer.prepare()
                            exoPlayer.playWhenReady = true
                            return
                        }
                        Toast.makeText(
                            this@PlayerActivity,
                            "Server offline or stream format unsupported (${error.errorCodeName}).",
                            Toast.LENGTH_SHORT
                        ).show()
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (playbackState == Player.STATE_READY) {
                            findViewById<ImageView>(R.id.btnPlayPause).setImageResource(android.R.drawable.ic_media_pause)
                        } else if (playbackState == Player.STATE_ENDED && exoPlayer.isCurrentMediaItemLive) {
                            exoPlayer.seekToDefaultPosition()
                            exoPlayer.prepare()
                            exoPlayer.playWhenReady = true
                        }
                    }
                })
            }
    }

    @OptIn(UnstableApi::class)
    private fun playStream(server: StreamServer) {
        player?.let { exoPlayer ->
            exoPlayer.stop()
            exoPlayer.clearMediaItems()
            val mediaSource = StreamSourceFactory.createMediaSource(server, currentChannel)
            exoPlayer.setMediaSource(mediaSource)
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
        }
    }

    private fun setupControls() {
        findViewById<ImageView>(R.id.btnBack).setOnClickListener { finish() }

        val btnPlayPause = findViewById<ImageView>(R.id.btnPlayPause)
        btnPlayPause.setOnClickListener {
            player?.let {
                if (it.isPlaying) {
                    it.pause()
                    btnPlayPause.setImageResource(android.R.drawable.ic_media_play)
                } else {
                    it.play()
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
    }

    override fun onDestroy() {
        super.onDestroy()
        player?.release()
        player = null
    }
}