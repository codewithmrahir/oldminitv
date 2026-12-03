package com.mtv.minitv

import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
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
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import com.android.volley.Request
import com.android.volley.toolbox.StringRequest
import com.android.volley.toolbox.Volley
import org.json.JSONArray


class MainActivity : AppCompatActivity() {

    private lateinit var rvChannels: RecyclerView
    private lateinit var adapter: ChannelAdapter
    private lateinit var etSearch: EditText
    private lateinit var btnSearch: ImageView
    private var isSearchOpen = false

    // Player Elements
    private var player: ExoPlayer? = null
    private lateinit var rootLayout: LinearLayout
    private lateinit var playerContainer: RelativeLayout
    private lateinit var playerView: PlayerView
    private lateinit var playerTopOverlay: RelativeLayout
    private lateinit var playerBottomOverlay: RelativeLayout
    private lateinit var serverContainer: LinearLayout
    private lateinit var btnClosePlayer: ImageView
    private lateinit var btnLock: ImageView
    private lateinit var btnPlayPause: ImageView
    private lateinit var btnFullscreen: ImageView
    private lateinit var btnAspectRatio: ImageView
    private lateinit var headerLayout: RelativeLayout
    private lateinit var categoryScrollView: HorizontalScrollView
    private lateinit var categoryContainer: LinearLayout
    private val syncHandler = Handler(Looper.getMainLooper())
    private var syncRunnable: Runnable? = null

    // LibVLC instances
    private var libVLC: LibVLC? = null
    private var vlcMediaPlayer: MediaPlayer? = null

    private var isFullscreen = false
    private var isScreenLocked = false
    private var areControlsVisible = true
    private var currentResizeModeIndex = 0
    private var selectedCategory = "All"

    private var currentSelectedChannel: Channel? = null
    private var currentServerIndex: Int = 0

    private val hideHandler = Handler(Looper.getMainLooper())
    private val hideControlsRunnable = Runnable {
        if (!isScreenLocked && areControlsVisible && playerContainer.visibility == View.VISIBLE) {
            fadeOutControls()
        }
    }

    private val hideLockRunnable = Runnable {
        if (isScreenLocked) {
            btnLock.animate().alpha(0f).setDuration(250).withEndAction {
                btnLock.visibility = View.GONE
            }.start()
        }
    }

    // Default channels mutable list taaki Gist update hone par clear/add ho sake
    private val allChannels = arrayListOf(
        Channel(
            name = "Sony SAB HD",
            logoUrl = "https://raw.githubusercontent.com/tv-logo/tv-logos/main/countries/india/sony-sab-in.png",
            serverList = listOf("https://sliv.tgaadi.workers.dev/sabhd.m3u8"),
            category = "Entertainment"
        ),
        Channel(
            name = "Sony Pal SD",
            logoUrl = "https://raw.githubusercontent.com/tv-logo/tv-logos/main/countries/india/sony-pal-in.png",
            serverList = listOf("https://sliv.tgaadi.workers.dev/sonypalsd.m3u8"),
            category = "Entertainment"
        )
    )

    private val displayedList = ArrayList(allChannels)

    private fun isRunningOnTV(): Boolean {
        return try {
            val uiModeManager =
                getSystemService(Context.UI_MODE_SERVICE) as? android.app.UiModeManager
            uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
        } catch (e: Exception) {
            false
        }
    }

    private fun View.applyTvFocusEffect(scaleFactor: Float = 1.1f) {
        this.isFocusable = true
        this.isFocusableInTouchMode = false
        this.setOnFocusChangeListener { v, hasFocus ->
            if (hasFocus) {
                v.animate().scaleX(scaleFactor).scaleY(scaleFactor).setDuration(150).start()
            } else {
                v.animate().scaleX(1.0f).scaleY(1.0f).setDuration(150).start()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Edge-to-Edge enable karein
        WindowCompat.setDecorFitsSystemWindows(window, false)

        // Status bar & Navigation bar ko fully transparent karein
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT

        // Android 10+ (Q) par system ka grey/white contrast shade hatayein
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }

        // Android TV detection
        if (isRunningOnTV()) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        }

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }

        setContentView(R.layout.activity_main)

        initViews()
        initLibVlc()
        setupSystemWindowInsets()
        setupCategories()
        setupTopBarActions()
        allChannels.sortBy { it.name.lowercase() }
        displayedList.clear()
        displayedList.addAll(allChannels)
        setupRecyclerView()
        initializePlayer()
        setupPlayerActions()

        // Gist se channels load karein
        fetchChannelsGist()
    }

    private fun initLibVlc() {
        val args = arrayListOf(
            "--aout=opensles",
            "--audio-time-stretch",
            "--no-video",
            "--network-caching=300",
            "--live-caching=300",
            "--clock-jitter=0",
            "--clock-synchro=0"
        )
        libVLC = LibVLC(this, args)
        vlcMediaPlayer = MediaPlayer(libVLC)
    }

    private fun initViews() {
        rootLayout = findViewById(R.id.rootLayout)
        rvChannels = findViewById(R.id.rvChannels)
        etSearch = findViewById(R.id.etSearch)
        btnSearch = findViewById(R.id.btnSearch)
        headerLayout = findViewById(R.id.headerLayout)
        categoryScrollView = findViewById(R.id.categoryScrollView)
        categoryContainer = findViewById(R.id.categoryContainer)

        playerContainer = findViewById(R.id.playerContainer)
        playerView = findViewById(R.id.playerView)
        playerTopOverlay = findViewById(R.id.playerTopOverlay)
        playerBottomOverlay = findViewById(R.id.playerBottomOverlay)
        serverContainer = findViewById(R.id.serverContainer)
        btnClosePlayer = findViewById(R.id.btnClosePlayer)
        btnLock = findViewById(R.id.btnLock)
        btnPlayPause = findViewById(R.id.btnPlayPause)
        btnFullscreen = findViewById(R.id.btnFullscreen)
        btnAspectRatio = findViewById(R.id.btnAspectRatio)

        btnSearch.applyTvFocusEffect(1.15f)
        btnClosePlayer.applyTvFocusEffect(1.15f)
        btnLock.applyTvFocusEffect(1.15f)
        btnPlayPause.applyTvFocusEffect(1.15f)
        btnAspectRatio.applyTvFocusEffect(1.15f)
        btnFullscreen.applyTvFocusEffect(1.15f)
    }

    private fun setupCategories() {
        val categories = listOf("All", "Entertainment", "Movies", "Kids", "News", "Sports")
        categoryContainer.removeAllViews()

        for (cat in categories) {
            val tvCategory = TextView(this).apply {
                text = cat
                textSize = 13f
                setTextColor(Color.WHITE)
                setBackgroundResource(R.drawable.tv_pill_focus_bg)
                setPadding(36, 14, 36, 14)
                applyTvFocusEffect(1.08f)

                val params = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    setMargins(10, 0, 10, 0)
                }
                layoutParams = params

                setOnClickListener {
                    selectedCategory = cat
                    filterChannels(etSearch.text.toString())
                }
            }
            categoryContainer.addView(tvCategory)
        }
    }

    private fun setupServerTabs(servers: List<String>) {
        serverContainer.removeAllViews()
        servers.forEachIndexed { index, _ ->
            val btn = Button(this).apply {
                text = "SERVER ${index + 1}"
                textSize = 10f
                setTextColor(Color.WHITE)
                setBackgroundResource(
                    if (index == currentServerIndex) R.drawable.bg_server_selected
                    else R.drawable.bg_server_unselected
                )
                setPadding(20, 0, 20, 0)
                applyTvFocusEffect(1.08f)

                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    (28 * resources.displayMetrics.density).toInt()
                ).apply { setMargins(6, 0, 6, 0) }

                setOnClickListener {
                    for (i in 0 until serverContainer.childCount) {
                        serverContainer.getChildAt(i).setBackgroundResource(R.drawable.bg_server_unselected)
                    }
                    setBackgroundResource(R.drawable.bg_server_selected)
                    selectServer(index)
                    restartAutoHideTimer()
                }
            }
            serverContainer.addView(btn)
        }
    }

    private fun selectServer(index: Int) {
        val channel = currentSelectedChannel ?: return
        if (index < 0 || index >= channel.serverList.size) return

        currentServerIndex = index
        playStream(channel.serverList[currentServerIndex])
    }

    private fun setupSystemWindowInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(rootLayout) { _, insets ->
            val statusBarInsets = insets.getInsets(WindowInsetsCompat.Type.statusBars())

            // Sirf top padding dein (taaki header status bar me na ghuse), bottom hamesha 0 rakhein
            if (!isFullscreen) {
                rootLayout.setPadding(0, statusBarInsets.top, 0, 0)
            } else {
                rootLayout.setPadding(0, 0, 0, 0)
            }
            insets
        }
    }

    private fun setupTopBarActions() {
        btnSearch.setOnClickListener {
            isSearchOpen = !isSearchOpen
            if (isSearchOpen) {
                etSearch.visibility = View.VISIBLE
                etSearch.requestFocus()
                showKeyboard(etSearch)
            } else {
                hideKeyboard(etSearch)
                etSearch.visibility = View.GONE
                etSearch.text.clear()
                filterChannels("")
            }
        }

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                filterChannels(s.toString())
            }

            override fun afterTextChanged(s: Editable?) {}
        })
    }

    private fun showKeyboard(view: View) {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        view.postDelayed({
            imm.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
        }, 100)
    }

    private fun hideKeyboard(view: View) {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(view.windowToken, 0)
    }

    private fun filterChannels(query: String) {
        displayedList.clear()
        val filterPattern = query.lowercase().trim()

        for (channel in allChannels) {
            val matchesCategory = (selectedCategory == "All" || channel.category.equals(
                selectedCategory,
                ignoreCase = true
            ))
            val matchesSearch =
                filterPattern.isEmpty() || channel.name.lowercase().contains(filterPattern)

            if (matchesCategory && matchesSearch) {
                displayedList.add(channel)
            }
        }
        displayedList.sortBy { it.name.lowercase() }

        adapter.notifyDataSetChanged()
    }

    private fun setupRecyclerView() {
        val spanCount = if (isRunningOnTV()) 4 else 3
        rvChannels.layoutManager = GridLayoutManager(this, spanCount)

        adapter = ChannelAdapter(displayedList) { position, selectedChannel ->
            onChannelSelected(selectedChannel)
        }
        rvChannels.adapter = adapter
    }

    private fun onChannelSelected(channel: Channel) {
        currentSelectedChannel = channel
        currentServerIndex = 0
        playerContainer.visibility = View.VISIBLE
        setupServerTabs(channel.serverList)
        if (isRunningOnTV()) {
            toggleFullscreen(true)
        }
        if (channel.serverList.isNotEmpty()) {
            selectServer(0)
        }
        fadeInControls()
        restartAutoHideTimer()
    }

    private fun initializePlayer() {
        val httpDataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15000)
            .setReadTimeoutMs(15000)

        val mediaSourceFactory = DefaultMediaSourceFactory(httpDataSourceFactory)

        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .build()
            .also { exoPlayer ->
                playerView.player = exoPlayer

                // Full normal audio on karein
                exoPlayer.volume = 1.0f

                exoPlayer.addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        val channel = currentSelectedChannel
                        if (channel != null && currentServerIndex + 1 < channel.serverList.size) {
                            val nextServerIndex = currentServerIndex + 1
                            Toast.makeText(
                                this@MainActivity,
                                "Server ${currentServerIndex + 1} Offline. Switching...",
                                Toast.LENGTH_SHORT
                            ).show()
                            selectServer(nextServerIndex)
                        } else {
                            Toast.makeText(this@MainActivity, "Stream Offline", Toast.LENGTH_SHORT).show()
                        }
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (playbackState == Player.STATE_READY) {
                            btnPlayPause.setImageResource(android.R.drawable.ic_media_pause)
                        }
                    }
                })
            }
    }

    private fun playStream(url: String) {
        // 1. LibVLC ko band karein taaki CPU free rahe aur app hang na ho
        vlcMediaPlayer?.stop()

        // 2. ExoPlayer video aur audio dono ek sath bina delay ke chalayega
        player?.let { exo ->
            exo.volume = 1.0f
            val mediaItemBuilder = MediaItem.Builder().setUri(Uri.parse(url))
            if (url.contains(".m3u8", ignoreCase = true)) {
                mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
            } else if (url.contains(".mpd", ignoreCase = true)) {
                mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_MPD)
            }
            exo.setMediaItem(mediaItemBuilder.build())
            exo.prepare()
            exo.playWhenReady = true
        }
    }
    private fun setupPlayerActions() {
        btnClosePlayer.setOnClickListener {
            if (isFullscreen) {
                toggleFullscreen(false)
            } else {
                player?.stop()
                vlcMediaPlayer?.stop()
                playerContainer.visibility = View.GONE
                adapter.setSelected(-1)
            }
        }

        btnPlayPause.setOnClickListener {
            player?.let { exo ->
                if (exo.isPlaying) {
                    exo.pause()
                    vlcMediaPlayer?.pause()
                    btnPlayPause.setImageResource(android.R.drawable.ic_media_play)
                } else {
                    exo.play()
                    vlcMediaPlayer?.play()
                    btnPlayPause.setImageResource(android.R.drawable.ic_media_pause)
                }
            }
            restartAutoHideTimer()
        }

        val resizeModes = intArrayOf(
            AspectRatioFrameLayout.RESIZE_MODE_FIT,
            AspectRatioFrameLayout.RESIZE_MODE_FILL,
            AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
            AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH
        )
        val modeNames = arrayOf(
            "Fit to Screen",
            "Fill / Stretch",
            "Zoom / Crop",
            "Center / Original"
        )

        btnAspectRatio.setOnClickListener {
            if (!isScreenLocked) {
                currentResizeModeIndex = (currentResizeModeIndex + 1) % resizeModes.size
                playerView.resizeMode = resizeModes[currentResizeModeIndex]
                Toast.makeText(this, modeNames[currentResizeModeIndex], Toast.LENGTH_SHORT).show()
                restartAutoHideTimer()
            }
        }

        btnFullscreen.setOnClickListener {
            toggleFullscreen(!isFullscreen)
        }

        playerView.setOnClickListener {
            if (isScreenLocked) {
                btnLock.visibility = View.VISIBLE
                btnLock.alpha = 1f
                hideHandler.removeCallbacks(hideLockRunnable)
                hideHandler.postDelayed(hideLockRunnable, 3000)
                return@setOnClickListener
            }

            if (areControlsVisible) {
                fadeOutControls()
            } else {
                fadeInControls()
                restartAutoHideTimer()
            }
        }

        btnLock.setOnClickListener {
            isScreenLocked = !isScreenLocked
            if (isScreenLocked) {
                fadeOutControls()
                btnLock.visibility = View.VISIBLE
                btnLock.alpha = 1f
                btnLock.setImageResource(android.R.drawable.ic_lock_lock)
                btnLock.setColorFilter(Color.RED)
                Toast.makeText(this, "Screen Locked. Tap screen to unlock", Toast.LENGTH_SHORT)
                    .show()
                hideHandler.removeCallbacks(hideLockRunnable)
                hideHandler.postDelayed(hideLockRunnable, 2500)
            } else {
                hideHandler.removeCallbacks(hideLockRunnable)
                fadeInControls()
                btnLock.setImageResource(android.R.drawable.ic_lock_idle_lock)
                btnLock.setColorFilter(Color.WHITE)
                Toast.makeText(this, "Screen Unlocked", Toast.LENGTH_SHORT).show()
                restartAutoHideTimer()
            }
        }
    }

    private fun toggleFullscreen(enable: Boolean) {
        isFullscreen = enable
        val isTv = isRunningOnTV()

        if (enable) {
            if (isTv) {
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            } else {
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }

            hideSystemUI(true)
            rootLayout.setPadding(0, 0, 0, 0)
            headerLayout.visibility = View.GONE
            categoryScrollView.visibility = View.GONE
            rvChannels.visibility = View.GONE

            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT
            )
            playerContainer.layoutParams = params
            playerContainer.requestLayout()

        } else {
            if (isTv) {
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            } else {
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            }

            hideSystemUI(false)
            headerLayout.visibility = View.VISIBLE
            categoryScrollView.visibility = View.VISIBLE
            rvChannels.visibility = View.VISIBLE

            val density = resources.displayMetrics.density
            val heightInPx = if (isTv) (320 * density).toInt() else (230 * density).toInt()

            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                heightInPx
            )
            playerContainer.layoutParams = params
            playerContainer.requestLayout()

            setupSystemWindowInsets()
        }

        fadeInControls()
        restartAutoHideTimer()
    }

    private fun restartAutoHideTimer() {
        hideHandler.removeCallbacks(hideControlsRunnable)
        if (!isScreenLocked) {
            hideHandler.postDelayed(hideControlsRunnable, 2000)
        }
    }

    private fun fadeOutControls() {
        areControlsVisible = false
        val duration = 300L

        playerTopOverlay.animate().alpha(0f).setDuration(duration).withEndAction {
            playerTopOverlay.visibility = View.GONE
        }.start()

        playerBottomOverlay.animate().alpha(0f).setDuration(duration).withEndAction {
            playerBottomOverlay.visibility = View.GONE
        }.start()

        if (!isScreenLocked) {
            btnLock.animate().alpha(0f).setDuration(duration).withEndAction {
                btnLock.visibility = View.GONE
            }.start()
        }
    }

    private fun fadeInControls() {
        areControlsVisible = true
        val duration = 250L

        if (!isScreenLocked) {
            playerTopOverlay.visibility = View.VISIBLE
            playerTopOverlay.animate().alpha(1f).setDuration(duration).start()

            playerBottomOverlay.visibility = View.VISIBLE
            playerBottomOverlay.animate().alpha(1f).setDuration(duration).start()

            btnLock.visibility = View.VISIBLE
            btnLock.animate().alpha(1f).setDuration(duration).start()

            btnPlayPause.post {
                btnPlayPause.requestFocus()
            }
        }
    }

    private fun hideSystemUI(hide: Boolean) {
        val windowInsetsController = WindowCompat.getInsetsController(window, window.decorView)
        if (hide) {
            windowInsetsController.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            windowInsetsController.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            windowInsetsController.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onBackPressed() {
        val isTv = isRunningOnTV()

        if (isSearchOpen) {
            btnSearch.performClick()
            return
        }

        if (isFullscreen && !isTv) {
            toggleFullscreen(false)
            return
        }

        if (playerContainer.visibility == View.VISIBLE) {
            player?.stop()
            vlcMediaPlayer?.stop()
            playerContainer.visibility = View.GONE
            isFullscreen = false

            headerLayout.visibility = View.VISIBLE
            categoryScrollView.visibility = View.VISIBLE
            rvChannels.visibility = View.VISIBLE

            if (isTv) {
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            } else {
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            }

            adapter.setSelected(-1)
            hideSystemUI(false)
            return
        }

        super.onBackPressed()
    }

    override fun onPause() {
        super.onPause()
        player?.pause()
        vlcMediaPlayer?.pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        syncRunnable?.let { syncHandler.removeCallbacks(it) } // <-- Ye line add karein
        hideHandler.removeCallbacks(hideControlsRunnable)
        hideHandler.removeCallbacks(hideLockRunnable)
        player?.release()
        player = null
        vlcMediaPlayer?.stop()
        vlcMediaPlayer?.release()
        libVLC?.release()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER -> {
                if (playerContainer.visibility == View.VISIBLE) {
                    if (isScreenLocked) {
                        btnLock.visibility = View.VISIBLE
                        btnLock.alpha = 1f
                        btnLock.requestFocus()
                        hideHandler.removeCallbacks(hideLockRunnable)
                        hideHandler.postDelayed(hideLockRunnable, 3000)
                        return true
                    }

                    if (!areControlsVisible) {
                        fadeInControls()
                        btnPlayPause.requestFocus()
                        restartAutoHideTimer()
                        return true
                    }
                }

                currentFocus?.performClick()
                return true
            }

            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (playerContainer.visibility == View.VISIBLE && !areControlsVisible && !isScreenLocked) {
                    fadeInControls()
                    btnPlayPause.requestFocus()
                    restartAutoHideTimer()
                    return true
                }
            }

            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                btnPlayPause.performClick()
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun fetchChannelsGist() {
        // Beech ka commit hash hata kar end me ?t= lagaya hai
        val baseUrl = "https://gist.githubusercontent.com/MaheshAmbaliya/6e6026afaa96c20a72c0ff89c5b57254/raw/channels.json"
        val channelsJsonUrl = "$baseUrl?t=${System.currentTimeMillis()}"

        val stringRequest = object : com.android.volley.toolbox.StringRequest(
            Method.GET,
            channelsJsonUrl,
            { response ->
                try {
                    val jsonArray = JSONArray(response)
                    val fetchedList = ArrayList<Channel>()

                    for (i in 0 until jsonArray.length()) {
                        val obj = jsonArray.getJSONObject(i)

                        val id = obj.optString("id", "")
                        val name = obj.optString("name", "")
                        val logo = obj.optString("logo", "")
                        val logoUrl = obj.optString("logoUrl", logo)
                        val category = obj.optString("category", "All")

                        val servers = ArrayList<String>()
                        val serverArray = obj.optJSONArray("serverList")
                        if (serverArray != null) {
                            for (j in 0 until serverArray.length()) {
                                servers.add(serverArray.getString(j))
                            }
                        }

                        // JSON ke logo naam se res/drawable check karein
                        val resId = if (logo.isNotEmpty() && !logo.startsWith("http")) {
                            resources.getIdentifier(logo, "drawable", packageName)
                        } else {
                            0
                        }

                        // Saare 6 arguments match karke Channel object add karein
                        fetchedList.add(
                            Channel(
                                id = id,
                                name = name,
                                logo = logo,
                                logoUrl = logoUrl,
                                logoResId = resId,
                                category = category,
                                serverList = servers
                            )
                        )
                    }

                    // Channels list update
                    allChannels.clear()
                    allChannels.addAll(fetchedList)

                    allChannels.sortBy { it.name.lowercase() }

                    filterChannels(etSearch.text.toString())

                    if (isRunningOnTV() && displayedList.isNotEmpty()) {
                        rvChannels.requestFocus()
                    }

                    Toast.makeText(
                        this@MainActivity,
                        "Loaded ${allChannels.size} channels",
                        Toast.LENGTH_SHORT
                    ).show()

                } catch (e: Exception) {
                    e.printStackTrace()
                    Toast.makeText(
                        this@MainActivity,
                        "JSON Parse Error: ${e.message}",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            },
            { error ->
                val statusCode = error.networkResponse?.statusCode ?: 0
                Toast.makeText(
                    this@MainActivity,
                    "Failed to load channels (Code: $statusCode)",
                    Toast.LENGTH_SHORT
                ).show()
            }
        ) {
            override fun getHeaders(): MutableMap<String, String> {
                val headers = HashMap<String, String>()
                headers["User-Agent"] = "Mozilla/5.0 (Android; Mobile)"
                headers["Cache-Control"] = "no-cache, no-store, must-revalidate"
                headers["Pragma"] = "no-cache"
                return headers
            }
        }

        Volley.newRequestQueue(this).add(stringRequest)
    }
}