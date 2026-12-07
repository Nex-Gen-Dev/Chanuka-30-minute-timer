package com.chanukah.light30

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.PowerManager

/**
 * Background Jewish / Hasidic music for the last 5 minutes, from public internet-radio streams.
 * Tries each address in order and just stays quiet if none of them works.
 */
object Music {
    private val DEFAULT = listOf(
        Remote.Track("Chabad.org Music (radio)", "https://stream.radio.co/sdfd68a101/listen"),
        Remote.Track("Jewish Music Stream (radio)", "https://stream.jewishmusicstream.com:8000/;")
    )
    private var tracks: List<Remote.Track> = DEFAULT
    private var failures = 0
    private var custom = false

    private var player: MediaPlayer? = null
    private var index = 0
    private var wanted = false
    private var focus: AudioFocusRequest? = null

    fun isWanted() = wanted

    fun isPlaying(): Boolean = try { wanted && player?.isPlaying == true } catch (_: Exception) { false }

    fun start(context: Context) {
        if (wanted) return
        wanted = true
        index = 0
        failures = 0
        val list = Remote.playlist(context)
        custom = list.isNotEmpty()
        tracks = if (custom) list else DEFAULT
        play(context.applicationContext)
    }

    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    private fun play(c: Context) {
        release()
        if (!wanted) return
        if (index >= tracks.size) {
            if (custom) { // playlist finished (or none of it plays): carry on with the built-in radio
                Diag.log("Music", "playlist done, switching to radio")
                custom = false; tracks = DEFAULT; index = 0
            } else { wanted = false; return }
        }
        val track = tracks[index]
        val m = MediaPlayer()
        player = m
        try {
            m.setAudioAttributes(attrs)
            m.setWakeMode(c, PowerManager.PARTIAL_WAKE_LOCK)
            m.setDataSource(track.url)
            m.setOnPreparedListener {
                if (wanted && player === it) {
                    requestFocus(c)
                    it.start()
                    failures = 0
                    Diag.log("Music", "playing ${track.title}")
                    Remote.event(c, "play", track.title)
                }
            }
            m.setOnCompletionListener {
                index++; play(c) // next song (or the radio after the last one)
            }
            m.setOnErrorListener { _, _, _ ->
                Diag.log("Music", "failed: ${track.title}")
                failures++
                index++
                play(c) // next address
                true
            }
            m.prepareAsync()
        } catch (e: Exception) {
            failures++
            index++
            play(c)
        }
    }

    private fun requestFocus(c: Context) {
        val am = c.getSystemService(AudioManager::class.java)
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attrs)
            .setOnAudioFocusChangeListener { change ->
                try {
                    when (change) {
                        AudioManager.AUDIOFOCUS_LOSS,
                        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> player?.takeIf { it.isPlaying }?.pause()
                        AudioManager.AUDIOFOCUS_GAIN -> if (wanted) player?.start()
                    }
                } catch (e: Exception) { /* player was released */ }
            }
            .build()
        focus = req
        am.requestAudioFocus(req)
    }

    fun pause() {
        try { player?.takeIf { it.isPlaying }?.pause() } catch (e: Exception) { /* ignore */ }
    }

    fun resume() {
        if (!wanted) return
        try { player?.takeIf { !it.isPlaying }?.start() } catch (e: Exception) { /* still preparing */ }
    }

    fun stop(c: Context) {
        wanted = false
        release()
        focus?.let { c.getSystemService(AudioManager::class.java).abandonAudioFocusRequest(it) }
        focus = null
    }

    private fun release() {
        val m = player ?: return
        player = null
        try { m.release() } catch (e: Exception) { /* ignore */ }
    }
}
