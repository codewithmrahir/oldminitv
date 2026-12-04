package com.mtv.minitv

import java.io.Serializable

data class StreamServer(
    val url: String = "",
    val label: String = "",
    val mimeType: String? = null,
    val drmScheme: String = "",
    val drmLicense: String = "",
    val keyId: String = "",
    val key: String = "",
    val headers: Map<String, String> = emptyMap()
) : Serializable

data class Channel(
    val id: String = "",
    val name: String = "",
    val logo: String = "",
    val logoUrl: String = "",
    val logoResId: Int = 0, // Offline logo ke liye
    val category: String = "All",
    val serverList: List<String> = emptyList(),
    val servers: List<StreamServer> = emptyList(),
    val drmScheme: String = "",
    val drmLicense: String = "",
    val keyId: String = "",
    val key: String = "",
    val headers: Map<String, String> = emptyMap(),
    val mimeType: String? = null
) : Serializable
