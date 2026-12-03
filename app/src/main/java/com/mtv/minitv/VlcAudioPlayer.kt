package com.mtv.minitv

import android.content.Context
import android.net.Uri
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer

class VlcAudioPlayer(context: Context) {

    private val libVlc: LibVLC = LibVLC(context, arrayListOf(
        "--aout=opensles",
        "--audio-time-stretch",
        "-vvv"
    ))

    private val mediaPlayer: MediaPlayer = MediaPlayer(libVlc)

    fun playAudio(url: String) {
        try {
            val media = Media(libVlc, Uri.parse(url)).apply {
                addOption(":network-caching=1000")
                addOption(":no-video") // Video decode band, sirf audio chalega
            }
            mediaPlayer.media = media
            media.release()
            mediaPlayer.play()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun pause() {
        try {
            if (mediaPlayer.isPlaying) {
                mediaPlayer.pause()
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun resume() {
        try {
            if (!mediaPlayer.isPlaying) {
                mediaPlayer.play()
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun stop() {
        try {
            mediaPlayer.stop()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun release() {
        try {
            mediaPlayer.stop()
            mediaPlayer.release()
            libVlc.release()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}