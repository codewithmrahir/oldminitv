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
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.zip.GZIPInputStream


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

    private var isFullscreen = false
    private var isScreenLocked = false
    private var areControlsVisible = true
    private var isUserPaused = false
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

    private val allChannels = ArrayList<Channel>()
    private val displayedList = ArrayList<Channel>()
    private val fetchExecutor = Executors.newSingleThreadExecutor()
    private val drawableIdCache = HashMap<String, Int>()
    @Volatile
    private var lastAppliedFeedSignature: String = ""
    @Volatile
    private var hasFreshNetworkFeed: Boolean = false
    private var retriedCurrentChannelOnAuthError: Boolean = false
    private var retriedWithMobileUa: Boolean = false
    private var retriedWithAltMime: Boolean = false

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
        setupSystemWindowInsets()
        setupCategories()
        setupTopBarActions()
        setupRecyclerView()
        initializePlayer()
        setupPlayerActions()

        // Remote feed se channels load karein
        fetchChannelsGist()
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
        val dynamicCategories = LinkedHashSet<String>()
        for (channel in allChannels) {
            val cat = channel.category.trim()
            if (cat.isNotEmpty() && !cat.equals("All", ignoreCase = true)) {
                dynamicCategories.add(cat)
            }
        }

        categoryContainer.removeAllViews()
        if (dynamicCategories.isEmpty()) {
            selectedCategory = "All"
            categoryScrollView.visibility = View.GONE
            return
        }

        if (!isFullscreen) {
            categoryScrollView.visibility = View.VISIBLE
        }

        val categories = ArrayList<String>(dynamicCategories.size + 1)
        categories.add("All")
        categories.addAll(dynamicCategories)

        if (categories.none { it.equals(selectedCategory, ignoreCase = true) }) {
            selectedCategory = "All"
        }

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

    private fun getChannelServers(channel: Channel): List<StreamServer> {
        return if (channel.servers.isNotEmpty()) {
            channel.servers
        } else {
            channel.serverList.map { StreamServer(url = it) }
        }
    }

    private fun setupServerTabs(channel: Channel) {
        val servers = getChannelServers(channel)
        serverContainer.removeAllViews()
        servers.forEachIndexed { index, server ->
            val btn = Button(this).apply {
                text = server.label.ifBlank { "SERVER ${index + 1}" }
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
        val servers = getChannelServers(channel)
        if (index < 0 || index >= servers.size) return

        currentServerIndex = index
        playStream(servers[currentServerIndex], channel)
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

    private fun parseHeaderString(raw: String): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        if (raw.isBlank()) return map
        val boundaryRegex = Regex(
            """&(?=(?:User-Agent|user-agent|useragent|ua|Referer|referer|referrer|Origin|origin|Cookie|cookie|Authorization|authorization|auth)\s*[=:])""",
            RegexOption.IGNORE_CASE
        )
        for (line in raw.split('|', '\n')) {
            val parts = line.split(boundaryRegex)
            for (pair in parts) {
                val trimmedPair = pair.trim()
                if (trimmedPair.isEmpty()) continue
                val eqIdx = trimmedPair.indexOf('=')
                val colonIdx = trimmedPair.indexOf(':')
                val splitIdx = when {
                    colonIdx > 0 && (eqIdx == -1 || colonIdx < eqIdx) &&
                        !trimmedPair.substring(0, colonIdx).contains("http", ignoreCase = true) -> colonIdx
                    eqIdx > 0 -> eqIdx
                    else -> -1
                }
                if (splitIdx > 0) {
                    val key = trimmedPair.substring(0, splitIdx).trim()
                    val value = trimmedPair.substring(splitIdx + 1).trim().trim('"', '\'')
                    if (key.isNotEmpty() && value.isNotEmpty()) {
                        map[key] = value
                    }
                }
            }
        }
        return map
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

        adapter.notifyDataSetChanged()
    }

    private fun setupRecyclerView() {
        val spanCount = if (isRunningOnTV()) 4 else 3
        rvChannels.layoutManager = GridLayoutManager(this, spanCount)
        rvChannels.setHasFixedSize(true)
        rvChannels.setItemViewCacheSize(24)

        adapter = ChannelAdapter(displayedList) { position, selectedChannel ->
            onChannelSelected(selectedChannel)
        }
        rvChannels.adapter = adapter
    }

    private fun onChannelSelected(channel: Channel) {
        currentSelectedChannel = channel
        currentServerIndex = 0
        retriedCurrentChannelOnAuthError = false
        retriedWithMobileUa = false
        retriedWithAltMime = false
        val servers = getChannelServers(channel)
        playerContainer.visibility = View.VISIBLE
        setupServerTabs(channel)
        if (isRunningOnTV()) {
            toggleFullscreen(true)
        }
        if (servers.isNotEmpty()) {
            selectServer(0)
        }
        fadeInControls()
        restartAutoHideTimer()
    }

    @OptIn(UnstableApi::class)
    private fun initializePlayer() {
        val trackSelector = DefaultTrackSelector(this)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                15_000,
                50_000,
                2_500,
                5_000
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        player = ExoPlayer.Builder(this)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .build()
            .also { exoPlayer ->
                playerView.player = exoPlayer

                // Full normal audio on karein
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

                        val httpCause = findHttpErrorCause(error)
                        val channel = currentSelectedChannel
                        val servers = channel?.let { getChannelServers(it) }.orEmpty()

                        if (channel != null &&
                            currentServerIndex in servers.indices &&
                            !retriedWithMobileUa &&
                            httpCause != null &&
                            (httpCause.responseCode == 401 || httpCause.responseCode == 403)
                        ) {
                            retriedWithMobileUa = true
                            val activeServer = servers[currentServerIndex]
                            val mobileHeaders = LinkedHashMap(activeServer.headers).apply {
                                put("User-Agent", StreamSourceFactory.JIO_MOBILE_USER_AGENT)
                            }
                            playStream(activeServer.copy(headers = mobileHeaders), channel)
                            return
                        }

                        if (channel != null &&
                            currentServerIndex in servers.indices &&
                            !retriedWithAltMime &&
                            (error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
                                error.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED)
                        ) {
                            retriedWithAltMime = true
                            val activeServer = servers[currentServerIndex]
                            val currentMime = StreamSourceFactory.resolveServer(activeServer, channel).mimeType
                            val nextMime = if (currentMime == androidx.media3.common.MimeTypes.APPLICATION_MPD) {
                                androidx.media3.common.MimeTypes.APPLICATION_M3U8
                            } else {
                                androidx.media3.common.MimeTypes.APPLICATION_MPD
                            }
                            playStream(activeServer.copy(mimeType = nextMime), channel)
                            return
                        }

                        if (channel != null && currentServerIndex + 1 < servers.size) {
                            val nextServerIndex = currentServerIndex + 1
                            retriedWithMobileUa = false
                            retriedWithAltMime = false
                            Toast.makeText(
                                this@MainActivity,
                                "Server ${currentServerIndex + 1} Offline. Switching...",
                                Toast.LENGTH_SHORT
                            ).show()
                            selectServer(nextServerIndex)
                        } else if (channel != null &&
                            !retriedCurrentChannelOnAuthError &&
                            httpCause != null &&
                            (httpCause.responseCode == 401 || httpCause.responseCode == 403)
                        ) {
                            retriedCurrentChannelOnAuthError = true
                            Toast.makeText(
                                this@MainActivity,
                                "Refreshing stream token...",
                                Toast.LENGTH_SHORT
                            ).show()
                            refreshFeedAndRetryChannel(channel)
                        } else {
                            val codeLabel = httpCause?.let { "HTTP ${it.responseCode} (${error.errorCodeName})" }
                                ?: error.errorCodeName
                            Toast.makeText(
                                this@MainActivity,
                                "Stream error: $codeLabel",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (playbackState == Player.STATE_READY) {
                            btnPlayPause.setImageResource(android.R.drawable.ic_media_pause)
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
    private fun playStream(server: StreamServer, channel: Channel? = currentSelectedChannel) {
        isUserPaused = false
        player?.let { exo ->
            exo.stop()
            exo.clearMediaItems()
            exo.volume = 1.0f
            val mediaSource = StreamSourceFactory.createMediaSource(server, channel)
            exo.setMediaSource(mediaSource)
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
                player?.clearMediaItems()
                playerContainer.visibility = View.GONE
                adapter.setSelected(-1)
            }
        }

        btnPlayPause.setOnClickListener {
            player?.let { exo ->
                if (exo.isPlaying) {
                    isUserPaused = true
                    exo.pause()
                    btnPlayPause.setImageResource(android.R.drawable.ic_media_play)
                } else {
                    isUserPaused = false
                    exo.play()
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
            categoryScrollView.visibility = if (categoryContainer.childCount > 0) View.VISIBLE else View.GONE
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
            player?.clearMediaItems()
            playerContainer.visibility = View.GONE
            isFullscreen = false

            headerLayout.visibility = View.VISIBLE
            categoryScrollView.visibility = if (categoryContainer.childCount > 0) View.VISIBLE else View.GONE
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

    override fun onResume() {
        super.onResume()
        if (playerContainer.visibility == View.VISIBLE && !isUserPaused) {
            player?.play()
        }
    }

    override fun onPause() {
        super.onPause()
        player?.pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        fetchExecutor.shutdownNow()
        syncRunnable?.let { syncHandler.removeCallbacks(it) }
        hideHandler.removeCallbacks(hideControlsRunnable)
        hideHandler.removeCallbacks(hideLockRunnable)
        player?.release()
        player = null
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

    @OptIn(UnstableApi::class)
    private fun findHttpErrorCause(error: Throwable?): HttpDataSource.InvalidResponseCodeException? {
        var current = error
        while (current != null) {
            if (current is HttpDataSource.InvalidResponseCodeException) {
                return current
            }
            current = current.cause
        }
        return null
    }

    private fun refreshFeedAndRetryChannel(targetChannel: Channel) {
        val baseUrl = "https://minitv-b3742-default-rtdb.firebaseio.com/Channel.json"
        val prefs = getSharedPreferences("MiniTvChannelCache", Context.MODE_PRIVATE)
        fetchExecutor.execute {
            fetchChannelsFromUrlSync(baseUrl, prefs, depth = 0)
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    val refreshed = allChannels.firstOrNull {
                        (targetChannel.id.isNotEmpty() && it.id == targetChannel.id) ||
                            it.name.equals(targetChannel.name, ignoreCase = true)
                    }
                    if (refreshed != null) {
                        currentSelectedChannel = refreshed
                        currentServerIndex = 0
                        setupServerTabs(refreshed)
                        val servers = getChannelServers(refreshed)
                        if (servers.isNotEmpty()) {
                            playStream(servers[0], refreshed)
                        }
                    }
                }
            }
        }
    }

    private fun fetchChannelsGist() {
        val baseUrl = "https://minitv-b3742-default-rtdb.firebaseio.com/Channel.json"
        val prefs = getSharedPreferences("MiniTvChannelCache", Context.MODE_PRIVATE)

        fetchExecutor.execute {
            // 1. Instant cache-first load (<10ms) so channels appear immediately
            val cachedRaw = prefs.getString("cached_raw_feed", null)
            if (!cachedRaw.isNullOrBlank()) {
                try {
                    val cachedResult = parseFeedPayload(cachedRaw)
                    if (cachedResult.channels.isNotEmpty()) {
                        val sig = "${cachedRaw.length}:${cachedRaw.hashCode()}"
                        lastAppliedFeedSignature = sig
                        runOnUiThread {
                            if (!isFinishing && !isDestroyed) {
                                applyFetchedChannels(cachedResult.channels, showToast = false)
                            }
                        }
                    }
                } catch (_: Exception) {
                }
            }

            // 2. Always fetch fresh feed in background so stream tokens & Firebase updates stay fresh
            fetchChannelsFromUrlSync(baseUrl, prefs, depth = 0)
        }
    }

    private data class ParsedFeedResult(
        val channels: List<Channel>,
        val fallbackUrl: String?
    )

    private fun fetchChannelsFromUrlSync(
        url: String,
        prefs: android.content.SharedPreferences,
        depth: Int
    ): Boolean {
        var connection: HttpURLConnection? = null
        val hasCachedChannels = lastAppliedFeedSignature.isNotEmpty()
        try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 10_000
                instanceFollowRedirects = true
                useCaches = false
                setRequestProperty("User-Agent", "Mozilla/5.0 (Android; Mobile)")
                setRequestProperty("Accept", "application/json, text/plain, */*")
                setRequestProperty("Accept-Encoding", "gzip")
                setRequestProperty("Cache-Control", "no-cache")
            }

            val statusCode = connection.responseCode
            if (statusCode !in 200..299) {
                if (!hasCachedChannels && depth == 0) {
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            Toast.makeText(
                                this@MainActivity,
                                "Failed to load channels (Code: $statusCode)",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
                return false
            }

            val inputStream = if ("gzip".equals(connection.contentEncoding, ignoreCase = true)) {
                GZIPInputStream(connection.inputStream)
            } else {
                connection.inputStream
            }
            val rawResponse = BufferedReader(InputStreamReader(inputStream, Charsets.UTF_8)).use {
                it.readText()
            }
            val trimmed = rawResponse.trim()
            val parsed = parseFeedPayload(trimmed)

            if (parsed.channels.isEmpty() && parsed.fallbackUrl != null && depth < 2) {
                return fetchChannelsFromUrlSync(parsed.fallbackUrl, prefs, depth + 1)
            }

            if (parsed.channels.isNotEmpty()) {
                hasFreshNetworkFeed = true
                val newSig = "${trimmed.length}:${trimmed.hashCode()}"
                prefs.edit().putString("cached_raw_feed", trimmed).apply()

                if (newSig != lastAppliedFeedSignature) {
                    val hadChannelsBefore = lastAppliedFeedSignature.isNotEmpty()
                    lastAppliedFeedSignature = newSig
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            applyFetchedChannels(parsed.channels, showToast = !hadChannelsBefore)
                        }
                    }
                }
                return true
            } else if (!hasCachedChannels && depth == 0) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        Toast.makeText(
                            this@MainActivity,
                            "No channels found in feed",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
            if (!hasCachedChannels && depth == 0) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        Toast.makeText(
                            this@MainActivity,
                            "Failed to load channels: ${e.message}",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
        } finally {
            connection?.disconnect()
        }
        return false
    }

    private fun applyFetchedChannels(channels: List<Channel>, showToast: Boolean) {
        allChannels.clear()
        allChannels.addAll(channels)
        setupCategories()
        filterChannels(etSearch.text.toString())

        if (isRunningOnTV() && displayedList.isNotEmpty()) {
            rvChannels.requestFocus()
        }

        if (showToast) {
            Toast.makeText(
                this@MainActivity,
                "Loaded ${allChannels.size} channels",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun parseFeedPayload(trimmed: String): ParsedFeedResult {
        val fetchedList = ArrayList<Channel>()
        var firstFallbackUrl: String? = null
        var baseStreamUrl = ""

        when {
            trimmed.startsWith("[") -> {
                val jsonArray = JSONArray(trimmed)
                for (i in 0 until jsonArray.length()) {
                    val item = jsonArray.opt(i)
                    when (item) {
                        is JSONObject -> {
                            parseChannelObject(item, baseStreamUrl)?.let { fetchedList.add(it) }
                        }
                        is String -> {
                            val str = item.trim()
                            if (str.startsWith("http", ignoreCase = true)) {
                                if (firstFallbackUrl == null) firstFallbackUrl = str
                                if (baseStreamUrl.isEmpty()) baseStreamUrl = str
                            }
                        }
                    }
                }
            }

            trimmed.startsWith("{") -> {
                val rootObj = JSONObject(trimmed)
                val nestedArray = rootObj.optJSONArray("channels")
                    ?: rootObj.optJSONArray("Channel")
                    ?: rootObj.optJSONArray("data")

                if (nestedArray != null) {
                    for (i in 0 until nestedArray.length()) {
                        val item = nestedArray.opt(i)
                        if (item is JSONObject) {
                            parseChannelObject(item, baseStreamUrl)?.let { fetchedList.add(it) }
                        } else if (item is String && item.startsWith("http", ignoreCase = true)) {
                            if (firstFallbackUrl == null) firstFallbackUrl = item.trim()
                            if (baseStreamUrl.isEmpty()) baseStreamUrl = item.trim()
                        }
                    }
                } else if (rootObj.has("name") && (rootObj.has("serverList") || rootObj.has("servers") || rootObj.has("url"))) {
                    parseChannelObject(rootObj, baseStreamUrl)?.let { fetchedList.add(it) }
                } else {
                    val keys = rootObj.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        val value = rootObj.opt(key)
                        when (value) {
                            is JSONObject -> {
                                parseChannelObject(value, baseStreamUrl)?.let { fetchedList.add(it) }
                            }
                            is String -> {
                                val str = value.trim()
                                if (str.startsWith("http", ignoreCase = true)) {
                                    if (firstFallbackUrl == null) firstFallbackUrl = str
                                    if (baseStreamUrl.isEmpty()) baseStreamUrl = str
                                }
                            }
                        }
                    }
                }
            }

            trimmed.startsWith("#EXTM3U", ignoreCase = true) || trimmed.contains("#EXTINF", ignoreCase = true) -> {
                fetchedList.addAll(parseM3uChannels(trimmed))
            }

            trimmed.startsWith("http", ignoreCase = true) -> {
                firstFallbackUrl = trimmed.lines().first().trim()
            }
        }

        return ParsedFeedResult(fetchedList, firstFallbackUrl)
    }

    private fun resolveChannelUrl(rawUrl: String, baseStreamUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            return trimmed
        }
        if (baseStreamUrl.isEmpty()) return trimmed
        val cleanBase = baseStreamUrl.trimEnd('/')
        val cleanPath = trimmed.trimStart('/')
        return "$cleanBase/$cleanPath"
    }

    private fun parseChannelObject(obj: JSONObject, baseStreamUrl: String): Channel? {
        val id = obj.optString("id", "")
        val name = obj.optString("name", obj.optString("title", "")).trim()
        val logo = obj.optString("logo", obj.optString("tvgLogo", ""))
        val logoUrl = obj.optString("logoUrl", logo)
        val category = obj.optString("category", obj.optString("group", "All")).ifBlank { "All" }

        val channelHeaders = extractHeaders(obj)
        val channelDrmScheme = extractDrmScheme(obj)
        val channelDrmLicense = extractDrmLicense(obj)
        val channelKeyId = obj.optString("keyId", obj.optString("kid", ""))
        val channelKey = obj.optString("key", "")
        val channelMime = StreamSourceFactory.normalizeMimeType(
            obj.optString("mimeType", obj.optString("type", ""))
        )

        val serversUrlList = ArrayList<String>()
        val parsedServers = ArrayList<StreamServer>()
        val serverArray = obj.optJSONArray("serverList") ?: obj.optJSONArray("servers")
        if (serverArray != null) {
            for (j in 0 until serverArray.length()) {
                val rawItem = serverArray.opt(j)
                if (rawItem is JSONObject) {
                    val rawUrl = rawItem.optString(
                        "url",
                        rawItem.optString("streamUrl", rawItem.optString("mpd", rawItem.optString("link", "")))
                    )
                    val sUrl = resolveChannelUrl(rawUrl, baseStreamUrl)
                    if (sUrl.isNotEmpty()) {
                        val sHeaders = LinkedHashMap(channelHeaders).apply {
                            putAll(extractHeaders(rawItem))
                        }
                        val sScheme = extractDrmScheme(rawItem).ifBlank { channelDrmScheme }
                        val sLicense = extractDrmLicense(rawItem).ifBlank { channelDrmLicense }
                        val sKeyId = rawItem.optString("keyId", rawItem.optString("kid", channelKeyId))
                        val sKey = rawItem.optString("key", channelKey)
                        val sMime = StreamSourceFactory.normalizeMimeType(
                            rawItem.optString("mimeType", rawItem.optString("type", ""))
                        ) ?: channelMime
                        val sLabel = rawItem.optString("label", rawItem.optString("name", ""))

                        serversUrlList.add(sUrl)
                        parsedServers.add(
                            StreamServer(
                                url = sUrl,
                                label = sLabel,
                                mimeType = sMime,
                                drmScheme = sScheme,
                                drmLicense = sLicense,
                                keyId = sKeyId,
                                key = sKey,
                                headers = sHeaders
                            )
                        )
                    }
                } else {
                    val sUrl = resolveChannelUrl(serverArray.optString(j, ""), baseStreamUrl)
                    if (sUrl.isNotEmpty() && sUrl != "null") {
                        serversUrlList.add(sUrl)
                        parsedServers.add(
                            StreamServer(
                                url = sUrl,
                                mimeType = channelMime,
                                drmScheme = channelDrmScheme,
                                drmLicense = channelDrmLicense,
                                keyId = channelKeyId,
                                key = channelKey,
                                headers = channelHeaders
                            )
                        )
                    }
                }
            }
        }

        // Also support single-URL channel object ("url" / "streamUrl" / "mpd" / "server")
        if (parsedServers.isEmpty()) {
            val singleRaw = obj.optString(
                "url",
                obj.optString("streamUrl", obj.optString("mpd", obj.optString("server", "")))
            )
            val singleUrl = resolveChannelUrl(singleRaw, baseStreamUrl)
            if (singleUrl.isNotEmpty()) {
                serversUrlList.add(singleUrl)
                parsedServers.add(
                    StreamServer(
                        url = singleUrl,
                        mimeType = channelMime,
                        drmScheme = channelDrmScheme,
                        drmLicense = channelDrmLicense,
                        keyId = channelKeyId,
                        key = channelKey,
                        headers = channelHeaders
                    )
                )
            }
        }

        if (name.isEmpty() && parsedServers.isEmpty()) return null

        val resId = if (logo.isNotEmpty() && !logo.startsWith("http")) {
            drawableIdCache.getOrPut(logo) {
                resources.getIdentifier(logo, "drawable", packageName)
            }
        } else {
            0
        }

        return Channel(
            id = id,
            name = name.ifEmpty { "Channel" },
            logo = logo,
            logoUrl = logoUrl,
            logoResId = resId,
            category = category,
            serverList = serversUrlList,
            servers = parsedServers,
            drmScheme = channelDrmScheme,
            drmLicense = channelDrmLicense,
            keyId = channelKeyId,
            key = channelKey,
            headers = channelHeaders,
            mimeType = channelMime
        )
    }

    private fun parseM3uChannels(playlist: String): List<Channel> {
        val result = ArrayList<Channel>()
        var currentName = ""
        var currentLogo = ""
        var currentCategory = "All"
        var currentDrmScheme = ""
        var currentDrmLicense = ""
        val currentHeaders = LinkedHashMap<String, String>()

        for (rawLine in playlist.lines()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            when {
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    currentDrmScheme = ""
                    currentDrmLicense = ""
                    currentHeaders.clear()
                    currentName = line.substringAfterLast(',', "").trim()
                    currentLogo = extractM3uAttr(line, "tvg-logo")
                    currentCategory = extractM3uAttr(line, "group-title").ifBlank { "All" }
                    val infUa = extractM3uAttr(line, "http-user-agent").ifBlank { extractM3uAttr(line, "user-agent") }
                    if (infUa.isNotEmpty()) currentHeaders["User-Agent"] = infUa
                    val infRef = extractM3uAttr(line, "http-referrer").ifBlank { extractM3uAttr(line, "referer") }
                    if (infRef.isNotEmpty()) currentHeaders["Referer"] = infRef
                    val infCookie = extractM3uAttr(line, "http-cookie").ifBlank { extractM3uAttr(line, "cookie") }
                    if (infCookie.isNotEmpty()) currentHeaders["Cookie"] = infCookie
                }

                line.startsWith("#KODIPROP:", ignoreCase = true) -> {
                    val prop = line.substringAfter("#KODIPROP:", "").trim()
                    val key = prop.substringBefore('=', "").trim().lowercase()
                    val value = prop.substringAfter('=', "").trim()
                    when (key) {
                        "inputstream.adaptive.license_type" -> {
                            currentDrmScheme = when {
                                value.contains("clearkey", ignoreCase = true) -> "clearkey"
                                value.contains("widevine", ignoreCase = true) -> "widevine"
                                value.contains("playready", ignoreCase = true) -> "playready"
                                else -> value
                            }
                        }
                        "inputstream.adaptive.license_key" -> {
                            currentDrmLicense = value
                        }
                        "inputstream.adaptive.stream_headers",
                        "inputstream.adaptive.manifest_headers",
                        "inputstream.adaptive.play_headers" -> {
                            currentHeaders.putAll(parseHeaderString(value))
                        }
                    }
                }

                line.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                    val opt = line.substringAfter("#EXTVLCOPT:", "").trim()
                    val key = opt.substringBefore('=', "").trim().lowercase()
                    val value = opt.substringAfter('=', "").trim().trim('"', '\'')
                    when (key) {
                        "http-user-agent" -> if (value.isNotEmpty()) currentHeaders["User-Agent"] = value
                        "http-referrer", "http-referer" -> if (value.isNotEmpty()) currentHeaders["Referer"] = value
                        "http-origin" -> if (value.isNotEmpty()) currentHeaders["Origin"] = value
                        "http-cookie" -> if (value.isNotEmpty()) currentHeaders["Cookie"] = value
                    }
                }

                line.startsWith("#EXTHTTP:", ignoreCase = true) -> {
                    val jsonStr = line.substringAfter("#EXTHTTP:", "").trim()
                    try {
                        val obj = JSONObject(jsonStr)
                        val iter = obj.keys()
                        while (iter.hasNext()) {
                            val k = iter.next()
                            val v = obj.optString(k, "")
                            if (k.isNotBlank() && v.isNotBlank()) currentHeaders[k] = v
                        }
                    } catch (_: Exception) {
                    }
                }

                !line.startsWith("#") -> {
                    val server = StreamServer(
                        url = line,
                        drmScheme = currentDrmScheme,
                        drmLicense = currentDrmLicense,
                        headers = LinkedHashMap(currentHeaders)
                    )
                    result.add(
                        Channel(
                            id = "${result.size + 1}",
                            name = currentName.ifBlank { "Channel ${result.size + 1}" },
                            logo = currentLogo,
                            logoUrl = currentLogo,
                            category = currentCategory,
                            serverList = listOf(line),
                            servers = listOf(server),
                            drmScheme = currentDrmScheme,
                            drmLicense = currentDrmLicense,
                            headers = LinkedHashMap(currentHeaders)
                        )
                    )
                    currentName = ""
                    currentLogo = ""
                    currentCategory = "All"
                    currentDrmScheme = ""
                    currentDrmLicense = ""
                    currentHeaders.clear()
                }
            }
        }
        return result
    }

    private fun extractM3uAttr(line: String, attrName: String): String {
        val regex = Regex("""$attrName\s*=\s*"([^"]*)"""", RegexOption.IGNORE_CASE)
        return regex.find(line)?.groupValues?.getOrNull(1)?.trim().orEmpty()
    }

    private fun extractDrmScheme(obj: JSONObject): String {
        return obj.optString(
            "drmScheme",
            obj.optString("drm_scheme", obj.optString("drmType", ""))
        ).trim()
    }

    private fun extractDrmLicense(obj: JSONObject): String {
        val direct = obj.optString(
            "drmLicense",
            obj.optString(
                "drm_license",
                obj.optString(
                    "licenseUrl",
                    obj.optString("license", obj.optString("clearKey", obj.optString("clearkey", "")))
                )
            )
        ).trim()
        if (direct.isNotEmpty()) return direct

        // Also support "keys": {"kid": "key"} or "keys": [{"keyId": "...", "key": "..."}]
        val keysObj = obj.optJSONObject("keys")
        if (keysObj != null) {
            val pairs = ArrayList<String>()
            val iter = keysObj.keys()
            while (iter.hasNext()) {
                val kid = iter.next()
                val k = keysObj.optString(kid, "")
                if (kid.isNotBlank() && k.isNotBlank()) pairs.add("$kid:$k")
            }
            if (pairs.isNotEmpty()) return pairs.joinToString(",")
        }

        val keysArr = obj.optJSONArray("keys")
        if (keysArr != null) {
            val pairs = ArrayList<String>()
            for (i in 0 until keysArr.length()) {
                val item = keysArr.optJSONObject(i) ?: continue
                val kid = item.optString("keyId", item.optString("kid", ""))
                val k = item.optString("key", item.optString("k", ""))
                if (kid.isNotBlank() && k.isNotBlank()) pairs.add("$kid:$k")
            }
            if (pairs.isNotEmpty()) return pairs.joinToString(",")
        }

        return ""
    }

    private fun extractHeaders(obj: JSONObject): Map<String, String> {
        val headers = LinkedHashMap<String, String>()
        for (fieldName in listOf("headers", "httpHeaders", "header")) {
            val raw = obj.opt(fieldName)
            when (raw) {
                is JSONObject -> {
                    val keys = raw.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = raw.optString(k, "")
                        if (k.isNotBlank() && v.isNotBlank()) {
                            headers[k] = v
                        }
                    }
                }
                is String -> {
                    if (raw.isNotBlank()) {
                        headers.putAll(parseHeaderString(raw))
                    }
                }
            }
        }
        val ua = obj.optString("userAgent", obj.optString("user-agent", ""))
        if (ua.isNotBlank()) headers["User-Agent"] = ua
        val referer = obj.optString("referer", obj.optString("Referer", ""))
        if (referer.isNotBlank()) headers["Referer"] = referer
        val origin = obj.optString("origin", obj.optString("Origin", ""))
        if (origin.isNotBlank()) headers["Origin"] = origin
        val cookie = obj.optString("cookie", obj.optString("Cookie", ""))
        if (cookie.isNotBlank()) headers["Cookie"] = cookie
        return headers
    }
}