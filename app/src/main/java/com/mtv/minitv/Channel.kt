package com.mtv.minitv

import java.io.Serializable

data class Channel(
    val id: String = "",
    val name: String = "",
    val logo: String = "",
    val logoUrl: String = "",
    val logoResId: Int = 0, // Offline logo ke liye
    val category: String = "All",
    val serverList: List<String> = emptyList()
) : Serializable
