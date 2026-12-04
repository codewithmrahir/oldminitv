package com.mtv.minitv

import android.net.Uri
import android.util.Base64
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.drm.DefaultDrmSessionManager
import androidx.media3.exoplayer.drm.DrmSessionManager
import androidx.media3.exoplayer.drm.FrameworkMediaDrm
import androidx.media3.exoplayer.drm.HttpMediaDrmCallback
import androidx.media3.exoplayer.drm.LocalMediaDrmCallback
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import org.json.JSONArray
import org.json.JSONObject
import java.net.CookieHandler
import java.net.CookieManager
import java.net.CookiePolicy
import java.net.URLDecoder
import java.util.UUID

@OptIn(UnstableApi::class)
object StreamSourceFactory {

    private const val DEFAULT_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
    const val JIO_MOBILE_USER_AGENT =
        "plaYtv/7.1.3 (Linux;Android 13) ExoPlayerLib/2.11.7"

    data class ResolvedStream(
        val url: String,
        val mimeType: String?,
        val drmScheme: String,
        val drmLicense: String,
        val clearKeyPairs: List<Pair<String, String>>,
        val headers: Map<String, String>
    )

    fun resolveServer(server: StreamServer, channel: Channel? = null): ResolvedStream {
        val rawUrl = server.url.trim()
        val headers = LinkedHashMap<String, String>()
        channel?.headers?.forEach { (k, v) -> putNormalizedHeader(headers, k, v) }
        server.headers.forEach { (k, v) -> putNormalizedHeader(headers, k, v) }

        var cleanUrl = rawUrl
        var drmScheme = server.drmScheme.ifBlank { channel?.drmScheme.orEmpty() }
        var drmLicense = server.drmLicense.ifBlank { channel?.drmLicense.orEmpty() }
        var mimeType = server.mimeType ?: channel?.mimeType

        val keyId = server.keyId.ifBlank { channel?.keyId.orEmpty() }
        val key = server.key.ifBlank { channel?.key.orEmpty() }
        if (keyId.isNotBlank() && key.isNotBlank() && drmLicense.isBlank()) {
            drmLicense = "$keyId:$key"
            if (drmScheme.isBlank()) drmScheme = "clearkey"
        }

        // Support pipe-separated params:
        // e.g. https://.../manifest.mpd|drmScheme=clearkey&drmLicense=kid:key&Referer=https://...
        // or   https://.../manifest.mpd|Cookie=__hdnea__=st=123~exp=456&User-Agent=...
        // or   https://.../manifest.mpd|kid:key
        val pipeIndex = rawUrl.indexOf('|')
        if (pipeIndex != -1) {
            cleanUrl = rawUrl.substring(0, pipeIndex).trim()
            val paramPart = rawUrl.substring(pipeIndex + 1).trim()
            if (paramPart.isNotEmpty()) {
                val pipeSegments = paramPart.split('|')
                val tokens = ArrayList<String>()
                val boundaryRegex = Regex(
                    """&(?=(?:drmScheme|drm_scheme|drm|drmType|drmLicense|drm_license|license|licenseUrl|clearkey|key|mimeType|mime|type|format|User-Agent|user-agent|useragent|ua|Referer|referer|referrer|Origin|origin|Cookie|cookie|Authorization|authorization|auth)=)""",
                    RegexOption.IGNORE_CASE
                )
                for (seg in pipeSegments) {
                    val trimmedSeg = seg.trim()
                    if (trimmedSeg.isEmpty()) continue
                    tokens.addAll(trimmedSeg.split(boundaryRegex))
                }

                for (token in tokens) {
                    val eqIndex = token.indexOf('=')
                    if (eqIndex == -1) {
                        // Direct "kid:key" ClearKey format after pipe
                        if (token.contains(':') && !token.startsWith("http", ignoreCase = true)) {
                            drmScheme = "clearkey"
                            drmLicense = token.trim()
                        }
                        continue
                    }
                    val paramKey = decodeParamSafe(token.substring(0, eqIndex)).trim()
                    val paramVal = decodeParamSafe(token.substring(eqIndex + 1)).trim()
                    when (paramKey.lowercase()) {
                        "drmscheme", "drm_scheme", "drm", "drmtype" -> drmScheme = paramVal
                        "drmlicense", "drm_license", "license", "licenseurl", "clearkey", "key" -> {
                            drmLicense = paramVal
                            if (drmScheme.isBlank() && paramVal.contains(':')) {
                                drmScheme = "clearkey"
                            }
                        }
                        "mimetype", "mime", "type", "format" -> mimeType = normalizeMimeType(paramVal)
                        "user-agent", "useragent", "ua" -> putNormalizedHeader(headers, "User-Agent", paramVal)
                        "referer", "referrer" -> putNormalizedHeader(headers, "Referer", paramVal)
                        "origin" -> putNormalizedHeader(headers, "Origin", paramVal)
                        "cookie" -> putNormalizedHeader(headers, "Cookie", paramVal)
                        "authorization", "auth" -> putNormalizedHeader(headers, "Authorization", paramVal)
                        else -> if (paramVal.isNotEmpty()) putNormalizedHeader(headers, paramKey, paramVal)
                    }
                }
            }
        }

        // Support #clearkey=kid:key fragment
        val hashIndex = cleanUrl.indexOf("#clearkey=", ignoreCase = true)
        if (hashIndex != -1) {
            drmScheme = "clearkey"
            drmLicense = cleanUrl.substring(hashIndex + "#clearkey=".length).trim()
            cleanUrl = cleanUrl.substring(0, hashIndex).trim()
        }

        val resolvedMimeType = normalizeMimeType(mimeType) ?: detectMimeType(cleanUrl, drmScheme)
        val clearKeyPairs = if (drmScheme.equals("clearkey", ignoreCase = true) ||
            (drmScheme.isBlank() && isInlineClearKey(drmLicense))
        ) {
            parseClearKeyPairs(drmLicense)
        } else {
            emptyList()
        }

        val resolvedScheme = when {
            clearKeyPairs.isNotEmpty() -> "clearkey"
            drmScheme.isNotBlank() -> drmScheme.lowercase()
            drmLicense.startsWith("http", ignoreCase = true) -> "widevine"
            else -> ""
        }

        return ResolvedStream(
            url = cleanUrl,
            mimeType = resolvedMimeType,
            drmScheme = resolvedScheme,
            drmLicense = drmLicense,
            clearKeyPairs = clearKeyPairs,
            headers = headers
        )
    }

    private fun putNormalizedHeader(map: MutableMap<String, String>, rawKey: String, rawValue: String) {
        val key = rawKey.trim()
        val value = rawValue.trim()
        if (key.isEmpty() || value.isEmpty()) return
        val canonicalKey = when (key.lowercase()) {
            "user-agent", "useragent", "user_agent", "ua" -> "User-Agent"
            "referer", "referrer" -> "Referer"
            "origin" -> "Origin"
            "cookie", "cookies" -> "Cookie"
            "authorization", "auth" -> "Authorization"
            else -> key
        }
        val existingKey = map.keys.firstOrNull { it.equals(canonicalKey, ignoreCase = true) }
        if (existingKey != null && existingKey != canonicalKey) {
            map.remove(existingKey)
        }
        map[canonicalKey] = value
    }

    private fun decodeParamSafe(value: String): String {
        if (!value.contains('%')) return value
        return try {
            URLDecoder.decode(value.replace("+", "%2B"), "UTF-8")
        } catch (_: Exception) {
            value
        }
    }

    fun createMediaSource(server: StreamServer, channel: Channel? = null): MediaSource {
        val existingHandler = CookieHandler.getDefault()
        if (existingHandler == null) {
            CookieHandler.setDefault(CookieManager(null, CookiePolicy.ACCEPT_ALL))
        } else if (existingHandler is CookieManager) {
            existingHandler.cookieStore.removeAll()
        }

        val resolved = resolveServer(server, channel)
        val explicitUserAgent = resolved.headers.entries
            .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }
            ?.value
            ?.takeIf { it.isNotBlank() }

        val userAgent = explicitUserAgent ?: selectDefaultUserAgent(resolved.url, resolved.mimeType)

        val requestHeaders = LinkedHashMap<String, String>()
        for ((k, v) in resolved.headers) {
            if (!k.equals("User-Agent", ignoreCase = true) && v.isNotBlank()) {
                requestHeaders[k] = v
            }
        }

        val httpDataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(userAgent)
            .setAllowCrossProtocolRedirects(true)
            .setKeepPostFor302Redirects(true)
            .setConnectTimeoutMs(20_000)
            .setReadTimeoutMs(20_000)
            .apply {
                if (requestHeaders.isNotEmpty()) {
                    setDefaultRequestProperties(requestHeaders)
                }
            }

        val mediaItemBuilder = MediaItem.Builder()
            .setUri(Uri.parse(resolved.url))

        resolved.mimeType?.let { mediaItemBuilder.setMimeType(it) }

        val drmSessionManager = buildDrmSessionManager(resolved, httpDataSourceFactory)
        val mediaItem = mediaItemBuilder.build()

        return when (resolved.mimeType) {
            MimeTypes.APPLICATION_MPD -> {
                DashMediaSource.Factory(httpDataSourceFactory)
                    .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(3))
                    .apply {
                        if (drmSessionManager != null) {
                            setDrmSessionManagerProvider { drmSessionManager }
                        }
                    }
                    .createMediaSource(mediaItem)
            }
            MimeTypes.APPLICATION_M3U8 -> {
                HlsMediaSource.Factory(httpDataSourceFactory)
                    .setAllowChunklessPreparation(false)
                    .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(3))
                    .apply {
                        if (drmSessionManager != null) {
                            setDrmSessionManagerProvider { drmSessionManager }
                        }
                    }
                    .createMediaSource(mediaItem)
            }
            else -> {
                DefaultMediaSourceFactory(httpDataSourceFactory)
                    .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(3))
                    .apply {
                        if (drmSessionManager != null) {
                            setDrmSessionManagerProvider { drmSessionManager }
                        }
                    }
                    .createMediaSource(mediaItem)
            }
        }
    }

    private fun selectDefaultUserAgent(url: String, mimeType: String?): String {
        val lower = url.lowercase()
        val isJioOrMobileDash = lower.contains("jiotv") ||
            lower.contains("jiomblive") ||
            lower.contains("jio") ||
            lower.contains("bpk-tv") ||
            mimeType == MimeTypes.APPLICATION_MPD
        return if (isJioOrMobileDash) JIO_MOBILE_USER_AGENT else DEFAULT_USER_AGENT
    }

    private fun buildDrmSessionManager(
        resolved: ResolvedStream,
        httpDataSourceFactory: DefaultHttpDataSource.Factory
    ): DrmSessionManager? {
        if (resolved.drmScheme.isBlank() && resolved.clearKeyPairs.isEmpty()) {
            return null
        }

        // 1. Inline ClearKey (kid:key pairs, {"kid":"key"} map, or JWK JSON)
        if (resolved.drmScheme == "clearkey") {
            val trimmedLicense = resolved.drmLicense.trim()
            val isAlreadyJwk = trimmedLicense.startsWith("{") &&
                try { JSONObject(trimmedLicense).has("keys") } catch (_: Exception) { false }

            val jwkJson = when {
                isAlreadyJwk -> trimmedLicense
                resolved.clearKeyPairs.isNotEmpty() -> buildClearKeyJwk(resolved.clearKeyPairs)
                else -> null
            }

            if (jwkJson != null) {
                val callback = LocalMediaDrmCallback(jwkJson.toByteArray(Charsets.UTF_8))
                return DefaultDrmSessionManager.Builder()
                    .setUuidAndExoMediaDrmProvider(C.CLEARKEY_UUID, FrameworkMediaDrm.DEFAULT_PROVIDER)
                    .setMultiSession(resolved.clearKeyPairs.size > 1)
                    .build(callback)
            }
        }

        // 2. Remote License Server URL (Widevine / PlayReady / remote ClearKey)
        if (resolved.drmLicense.startsWith("http", ignoreCase = true)) {
            val pipeIdx = resolved.drmLicense.indexOf('|')
            val cleanLicenseUrl = if (pipeIdx != -1) {
                resolved.drmLicense.substring(0, pipeIdx).trim()
            } else {
                resolved.drmLicense.trim()
            }
            val licenseHeaders = LinkedHashMap(resolved.headers)
            if (pipeIdx != -1) {
                val rawParams = resolved.drmLicense.substring(pipeIdx + 1)
                for (part in rawParams.split('&', '|')) {
                    val eqIdx = part.indexOf('=')
                    if (eqIdx > 0) {
                        val k = decodeParamSafe(part.substring(0, eqIdx)).trim()
                        val v = decodeParamSafe(part.substring(eqIdx + 1)).trim()
                        putNormalizedHeader(licenseHeaders, k, v)
                    }
                }
            }

            val drmUuid: UUID = when (resolved.drmScheme) {
                "clearkey" -> C.CLEARKEY_UUID
                "playready" -> C.PLAYREADY_UUID
                else -> C.WIDEVINE_UUID
            }
            val callback = HttpMediaDrmCallback(cleanLicenseUrl, httpDataSourceFactory)
            for ((k, v) in licenseHeaders) {
                callback.setKeyRequestProperty(k, v)
            }
            return DefaultDrmSessionManager.Builder()
                .setUuidAndExoMediaDrmProvider(drmUuid, FrameworkMediaDrm.DEFAULT_PROVIDER)
                .setMultiSession(true)
                .build(callback)
        }

        return null
    }

    fun detectMimeType(url: String, drmScheme: String = ""): String? {
        val lower = url.lowercase()
        val path = Uri.parse(url).path?.lowercase().orEmpty()
        return when {
            path.endsWith(".mpd") ||
                lower.contains(".mpd?") ||
                lower.contains(".mpd&") ||
                lower.contains("format=mpd") ||
                lower.contains("type=mpd") ||
                lower.contains("type=dash") ||
                lower.contains("/dash/") ||
                lower.contains(".mpd") -> MimeTypes.APPLICATION_MPD

            path.endsWith(".m3u8") ||
                lower.contains(".m3u8?") ||
                lower.contains("format=m3u8") ||
                lower.contains(".m3u8") -> MimeTypes.APPLICATION_M3U8

            path.contains(".ism/manifest") || path.contains(".isml/manifest") ->
                MimeTypes.APPLICATION_SS

            drmScheme.equals("clearkey", ignoreCase = true) ||
                drmScheme.equals("widevine", ignoreCase = true) -> MimeTypes.APPLICATION_MPD

            else -> null
        }
    }

    fun normalizeMimeType(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        return when (raw.trim().lowercase()) {
            "dash", "mpd", "application/dash+xml" -> MimeTypes.APPLICATION_MPD
            "hls", "m3u8", "application/x-mpegurl", "application/vnd.apple.mpegurl" -> MimeTypes.APPLICATION_M3U8
            "ss", "smoothstreaming", "ism", "application/vnd.ms-sstr+xml" -> MimeTypes.APPLICATION_SS
            else -> raw.trim()
        }
    }

    private fun isInlineClearKey(license: String): Boolean {
        val trimmed = license.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("http", ignoreCase = true)) return false
        return trimmed.startsWith("{") || trimmed.contains(':')
    }

    fun parseClearKeyPairs(raw: String): List<Pair<String, String>> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()

        if (trimmed.startsWith("{")) {
            return try {
                val obj = JSONObject(trimmed)
                val list = ArrayList<Pair<String, String>>()
                if (obj.has("keys")) {
                    val keysArray = obj.optJSONArray("keys") ?: JSONArray()
                    for (i in 0 until keysArray.length()) {
                        val item = keysArray.getJSONObject(i)
                        val kid = item.optString("kid", "")
                        val k = item.optString("k", "")
                        if (kid.isNotBlank() && k.isNotBlank()) {
                            list.add(kid to k)
                        }
                    }
                } else {
                    // Also support simple {"kid": "key"} ClearKey JSON map
                    val iter = obj.keys()
                    while (iter.hasNext()) {
                        val kid = iter.next()
                        val k = obj.optString(kid, "")
                        if (kid.isNotBlank() && k.isNotBlank()) {
                            list.add(kid to k)
                        }
                    }
                }
                list
            } catch (_: Exception) {
                emptyList()
            }
        }

        val pairs = ArrayList<Pair<String, String>>()
        for (entry in trimmed.split(',', ';')) {
            val clean = entry.trim()
            val idx = clean.indexOf(':')
            if (idx > 0 && idx < clean.length - 1) {
                val kid = clean.substring(0, idx).trim()
                val key = clean.substring(idx + 1).trim()
                if (kid.isNotEmpty() && key.isNotEmpty()) {
                    pairs.add(kid to key)
                }
            }
        }
        return pairs
    }

    fun buildClearKeyJwk(pairs: List<Pair<String, String>>): String {
        val keysArray = JSONArray()
        for ((kidRaw, keyRaw) in pairs) {
            val keyObj = JSONObject().apply {
                put("kty", "oct")
                put("kid", toBase64Url(kidRaw))
                put("k", toBase64Url(keyRaw))
            }
            keysArray.put(keyObj)
        }
        return JSONObject().apply {
            put("keys", keysArray)
            put("type", "temporary")
        }.toString()
    }

    private fun toBase64Url(value: String): String {
        val normalizedHex = value.replace("-", "").replace(" ", "").trim()
        return if (normalizedHex.length == 32 && normalizedHex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
            val bytes = ByteArray(16)
            for (i in 0 until 16) {
                bytes[i] = normalizedHex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
            Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
        } else {
            value.trim().trimEnd('=').replace('+', '-').replace('/', '_')
        }
    }
}
