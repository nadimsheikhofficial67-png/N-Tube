package com.edureminder.quicktube.desktop.player

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import com.edureminder.quicktube.core.common.MediaProbe
import com.edureminder.quicktube.core.common.QtLog
import com.edureminder.quicktube.core.common.Tools
import com.edureminder.quicktube.core.data.PlaybackHistoryRepository
import com.edureminder.quicktube.core.data.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.File
import java.util.concurrent.TimeUnit
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.FloatControl
import javax.sound.sampled.SourceDataLine
import kotlin.math.log10

/** What the desktop player is doing; the screens draw from this. */
data class DesktopPlayback(
    val title: String = "",
    val subtitle: String = "",
    val artwork: String? = null,
    /** The page or file being played (to reopen its screen). */
    val key: String? = null,
    val isVideo: Boolean = true,
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val ended: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val volume: Int = 100,
    val muted: Boolean = false,
    val speed: Float = 1f,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val error: String? = null,
) {
    val active get() = key != null
}

/**
 * Built-in FFmpeg + Java Sound multimedia player for Desktop (Windows, Linux, macOS).
 * Decodes every video/audio format (H.264, AV1, VP9, HEVC, Opus, AAC, MP3) directly using the bundled ffmpeg binary,
 * without requiring the user to install VLC or any external codec pack.
 */
class DesktopPlayer(
    private val history: PlaybackHistoryRepository? = null,
    private val settings: SettingsRepository? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(DesktopPlayback())
    val state: StateFlow<DesktopPlayback> = _state

    /** Called when the current item plays to its end (the music queue goes on to the next song). */
    var onEnded: (() -> Unit)? = null

    /** Where this item is remembered in the watch history ("web:<page>", "music:<page>", or a file path). */
    @Volatile private var historyKey: String? = null
    @Volatile private var lastSaved = 0L

    /** Bumped for every new frame; [frame] is the picture to draw. */
    val frameTick = mutableIntStateOf(0)
    @Volatile var frame: ImageBitmap? = null
        private set

    /** Always true because ffmpeg is bundled inside the app. */
    val available: Boolean = true

    // Active playback parameters for seeking / speed / pause-resume
    @Volatile private var currentUrl: String? = null
    @Volatile private var currentAudioUrl: String? = null
    @Volatile private var currentUserAgent: String? = null
    @Volatile private var playJob: Job? = null
    @Volatile private var videoProc: Process? = null
    @Volatile private var audioProc: Process? = null
    @Volatile private var audioLine: SourceDataLine? = null

    fun play(
        url: String, title: String, key: String, audioUrl: String? = null, isVideo: Boolean = true,
        subtitle: String = "", artwork: String? = null, startMs: Long = 0, durationMs: Long = 0, userAgent: String? = null, historyKey: String? = null,
    ) {
        saveProgress()
        stopProcesses()
        frame = null
        this.historyKey = historyKey
        this.currentUrl = url
        this.currentAudioUrl = audioUrl
        this.currentUserAgent = userAgent

        _state.value = DesktopPlayback(
            title = title, subtitle = subtitle, artwork = artwork, key = key, isVideo = isVideo,
            playing = true, buffering = true, durationMs = durationMs.coerceAtLeast(0L),
            volume = _state.value.volume, muted = _state.value.muted, speed = 1f,
        )

        playJob = scope.launch {
            val prefs = settings?.current()
            val keep = historyKey != null && prefs?.playHistory != false
            val resumeAt = if (startMs == 0L && keep && prefs?.resumePlayback != false) {
                history?.all()?.firstOrNull { it.key == historyKey }?.takeIf { it.durationMs <= 0 || it.positionMs < it.durationMs - 5_000 }?.positionMs ?: 0L
            } else startMs
            if (keep) history?.save(historyKey!!, title, resumeAt, durationMs.coerceAtLeast(0L), opened = true, thumbnail = artwork, uploader = subtitle)
            startSession(resumeAt)
        }
    }

    private fun startSession(startMs: Long) {
        stopProcesses()
        val url = currentUrl ?: return
        val audioUrl = currentAudioUrl
        val ua = currentUserAgent
        val isVideo = _state.value.isVideo
        val speed = _state.value.speed.coerceIn(0.25f, 2f)

        playJob = scope.launch {
            try {
                _state.update { it.copy(playing = true, buffering = true, ended = false, error = null, positionMs = startMs) }

                // Probe duration and dimensions if not yet known
                var durMs = _state.value.durationMs
                var vw = _state.value.videoWidth
                var vh = _state.value.videoHeight
                if (durMs <= 0 || (isVideo && (vw <= 0 || vh <= 0))) {
                    val info = probeMedia(url, ua)
                    if (info.first > 0) durMs = info.first
                    if (info.second > 0 && info.third > 0) {
                        vw = info.second
                        vh = info.third
                    }
                    _state.update { it.copy(durationMs = durMs, videoWidth = vw, videoHeight = vh) }
                }

                // Target render resolution (cap at 1280x720 for ultra-smooth software/canvas rendering)
                val (outW, outH) = if (!isVideo) {
                    0 to 0
                } else if (vw > 0 && vh > 0) {
                    val scale = minOf(1.0, 1280.0 / vw, 720.0 / vh)
                    val w = ((vw * scale).toInt() / 2 * 2).coerceAtLeast(160)
                    val h = ((vh * scale).toInt() / 2 * 2).coerceAtLeast(90)
                    w to h
                } else {
                    854 to 480
                }
                if (isVideo && (_state.value.videoWidth <= 0 || _state.value.videoHeight <= 0)) {
                    _state.update { it.copy(videoWidth = outW, videoHeight = outH) }
                }

                val fps = 24
                val startSec = "%.3f".format(java.util.Locale.US, startMs / 1000.0)
                val silent = System.getenv("QT_SNAPSHOT") != null

                // 1. Launch Audio decoder stream (44.1kHz 16-bit stereo PCM)
                val audioJob = if (!silent) launch(Dispatchers.IO) {
                    val aSource = audioUrl ?: url
                    val aCmd = buildList {
                        add(Tools.ffmpeg)
                        addAll(listOf("-hide_banner", "-nostdin", "-loglevel", "quiet"))
                        if (aSource.startsWith("http")) {
                            addAll(listOf("-reconnect", "1", "-reconnect_streamed", "1", "-reconnect_delay_max", "5"))
                            if (ua != null) addAll(listOf("-user_agent", ua))
                        }
                        if (startMs > 0) addAll(listOf("-ss", startSec))
                        addAll(listOf("-i", aSource, "-vn"))
                        if (speed != 1f) addAll(listOf("-af", "atempo=$speed"))
                        addAll(listOf("-ac", "2", "-ar", "44100", "-f", "s16le", "pipe:1"))
                    }
                    val proc = runCatching {
                        ProcessBuilder(aCmd).redirectError(ProcessBuilder.Redirect.DISCARD).start()
                    }.getOrNull() ?: return@launch
                    audioProc = proc
                    val fmt = AudioFormat(44100f, 16, 2, true, false)
                    val line = runCatching { AudioSystem.getSourceDataLine(fmt) }.getOrNull()
                    audioLine = line
                    if (line != null) {
                        runCatching {
                            line.open(fmt, 44100 * 4)
                            applyVolumeToLine(line)
                            line.start()
                        }
                    }
                    val buf = ByteArray(4096)
                    val ins = proc.inputStream
                    var bytesReadTotal = 0L
                    try {
                        while (isActive) {
                            val n = runCatching { ins.read(buf) }.getOrDefault(-1)
                            if (n < 0) break
                            if (line != null && !_state.value.muted) {
                                runCatching { line.write(buf, 0, n) }
                            } else {
                                // Muted or no audio device: pace at real-time audio rate (176,400 bytes/sec)
                                delay((n * 1000L / 176400L).coerceAtLeast(5L))
                            }
                            bytesReadTotal += n
                            // If audio-only playback, update clock from audio stream
                            if (!isVideo) {
                                val elapsedMs = (bytesReadTotal * 1000L / 176400L * speed).toLong()
                                _state.update { it.copy(buffering = false, positionMs = startMs + elapsedMs) }
                                saveProgress(now = false)
                            }
                        }
                    } finally {
                        runCatching { line?.stop(); line?.close() }
                        runCatching { if (proc.isAlive) proc.destroyForcibly() }
                    }
                } else null

                // 2. Launch Video decoder stream (raw BGRA frames at [fps])
                val videoJob = if (isVideo) launch(Dispatchers.IO) {
                    val vCmd = buildList {
                        add(Tools.ffmpeg)
                        addAll(listOf("-hide_banner", "-nostdin", "-loglevel", "quiet"))
                        if (url.startsWith("http")) {
                            addAll(listOf("-reconnect", "1", "-reconnect_streamed", "1", "-reconnect_delay_max", "5"))
                            if (ua != null) addAll(listOf("-user_agent", ua))
                        }
                        if (startMs > 0) addAll(listOf("-ss", startSec))
                        addAll(listOf("-i", url, "-an"))
                        val vf = buildList {
                            add("fps=$fps")
                            add("scale=$outW:$outH")
                            if (speed != 1f) add("setpts=PTS/$speed")
                        }.joinToString(",")
                        addAll(listOf("-vf", vf, "-pix_fmt", "bgra", "-f", "rawvideo", "pipe:1"))
                    }
                    val proc = runCatching {
                        ProcessBuilder(vCmd).redirectError(ProcessBuilder.Redirect.DISCARD).start()
                    }.getOrNull() ?: return@launch
                    videoProc = proc
                    val frameSize = outW * outH * 4
                    val bytes = ByteArray(frameSize)
                    val bitmaps = arrayOfNulls<Bitmap>(3)
                    var next = 0
                    val info = ImageInfo(outW, outH, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)
                    val dis = DataInputStream(BufferedInputStream(proc.inputStream, frameSize * 2))
                    val wallStart = System.nanoTime()
                    var frameIndex = 0L
                    try {
                        while (isActive) {
                            dis.readFully(bytes)
                            val slot = next
                            next = (next + 1) % 3
                            // Update Skia Bitmap on Dispatchers.Main (AWT EDT) so it NEVER races with Compose Canvas rendering
                            kotlinx.coroutines.withContext(Dispatchers.Main) {
                                val bmp = bitmaps[slot]?.takeIf { it.width == outW && it.height == outH }
                                    ?: Bitmap().also { it.allocPixels(info); bitmaps[slot] = it }
                                bmp.installPixels(info, bytes, outW * 4)
                                bmp.notifyPixelsChanged()
                                frame = bmp.asComposeImageBitmap()
                                frameTick.intValue++
                            }
                            frameIndex++

                            val mediaElapsedMs = (frameIndex * 1000L / fps * speed).toLong()
                            val wallTargetMs = frameIndex * 1000L / fps
                            val wallNowMs = (System.nanoTime() - wallStart) / 1_000_000L
                            _state.update { it.copy(buffering = false, positionMs = startMs + mediaElapsedMs) }
                            saveProgress(now = false)

                            val sleepMs = wallTargetMs - wallNowMs
                            if (sleepMs > 2) delay(sleepMs)
                        }
                    } catch (_: java.io.EOFException) {
                        // Normal end of video stream
                    } catch (_: Throwable) {
                        // Stream interrupted
                    } finally {
                        runCatching { if (proc.isAlive) proc.destroyForcibly() }
                    }
                } else null

                videoJob?.join()
                if (!isVideo) audioJob?.join() else audioJob?.cancel()

                if (isActive && _state.value.playing) {
                    _state.update { it.copy(playing = false, buffering = false, ended = true, positionMs = it.durationMs.takeIf { d -> d > 0 } ?: it.positionMs) }
                    saveProgress()
                    onEnded?.let { cb -> java.awt.EventQueue.invokeLater { cb() } }
                }
            } catch (_: CancellationException) {
                // Stopped or seeked
            } catch (e: Throwable) {
                QtLog.w(TAG, "Playback error", e)
                _state.update { it.copy(playing = false, buffering = false, error = "Couldn't play this media") }
            }
        }
    }

    private fun probeMedia(url: String, ua: String?): Triple<Long, Int, Int> = runCatching {
        if (!url.startsWith("http")) {
            val dur = MediaProbe.durationSec(url) * 1000L
            val cmd = listOf(
                Tools.ffprobe, "-v", "error", "-select_streams", "v:0",
                "-show_entries", "stream=width,height", "-of", "csv=p=0:s=x", url,
            )
            val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText().trim()
            p.waitFor(6, TimeUnit.SECONDS)
            val dims = out.lineSequence().firstOrNull { "x" in it }?.split('x')?.mapNotNull { it.toIntOrNull() }
            return Triple(dur.coerceAtLeast(0L), dims?.getOrNull(0) ?: 0, dims?.getOrNull(1) ?: 0)
        }
        val cmd = buildList {
            add(Tools.ffprobe)
            addAll(listOf("-v", "error"))
            if (ua != null) addAll(listOf("-user_agent", ua))
            addAll(listOf("-show_entries", "format=duration:stream=width,height", "-of", "default=noprint_wrappers=1", url))
        }
        val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
        val lines = p.inputStream.bufferedReader().readLines()
        if (!p.waitFor(8, TimeUnit.SECONDS)) { p.destroyForcibly() }
        var w = 0; var h = 0; var dur = 0L
        for (l in lines) {
            when {
                l.startsWith("width=") -> w = l.substringAfter('=').toIntOrNull() ?: w
                l.startsWith("height=") -> h = l.substringAfter('=').toIntOrNull() ?: h
                l.startsWith("duration=") -> dur = ((l.substringAfter('=').toDoubleOrNull() ?: 0.0) * 1000).toLong()
            }
        }
        Triple(dur, w, h)
    }.getOrDefault(Triple(0L, 0, 0))

    private fun stopProcesses() {
        playJob?.cancel()
        playJob = null
        runCatching { audioLine?.stop(); audioLine?.close() }
        audioLine = null
        runCatching { videoProc?.destroyForcibly() }
        videoProc = null
        runCatching { audioProc?.destroyForcibly() }
        audioProc = null
    }

    fun togglePlay() {
        val s = _state.value
        if (!s.active) return
        when {
            s.ended -> startSession(0L)
            s.playing -> pause()
            else -> resume()
        }
    }

    fun pause() {
        if (!_state.value.playing) return
        saveProgress()
        stopProcesses()
        _state.update { it.copy(playing = false, buffering = false) }
    }

    fun resume() {
        if (_state.value.playing || !_state.value.active) return
        val pos = if (_state.value.ended) 0L else _state.value.positionMs
        startSession(pos)
    }

    fun seekTo(ms: Long) {
        val d = _state.value.durationMs
        val target = if (d > 0) ms.coerceIn(0, d) else ms.coerceAtLeast(0)
        _state.update { it.copy(positionMs = target, ended = false) }
        if (_state.value.playing) {
            startSession(target)
        }
    }

    fun seekBy(deltaMs: Long) = seekTo(_state.value.positionMs + deltaMs)

    fun setVolume(v: Int) {
        val clamped = v.coerceIn(0, 150)
        _state.update { it.copy(volume = clamped, muted = false) }
        audioLine?.let(::applyVolumeToLine)
    }

    fun toggleMute() {
        val m = !_state.value.muted
        _state.update { it.copy(muted = m) }
        audioLine?.let(::applyVolumeToLine)
    }

    private fun applyVolumeToLine(line: SourceDataLine) {
        runCatching {
            if (line.isControlSupported(FloatControl.Type.MASTER_GAIN)) {
                val ctrl = line.getControl(FloatControl.Type.MASTER_GAIN) as FloatControl
                val s = _state.value
                if (s.muted || s.volume <= 0) {
                    ctrl.value = ctrl.minimum
                } else {
                    val db = (20.0 * log10(s.volume / 100.0)).toFloat().coerceIn(ctrl.minimum, ctrl.maximum)
                    ctrl.value = db
                }
            }
        }
    }

    fun setSpeed(speed: Float) {
        _state.update { it.copy(speed = speed) }
        if (_state.value.playing) {
            startSession(_state.value.positionMs)
        }
    }

    /** Saves where the current item is (watch history), at most every few seconds unless [now]. */
    private fun saveProgress(now: Boolean = true) {
        val key = historyKey ?: return
        val s = _state.value
        if (s.positionMs <= 0) return
        val t = System.currentTimeMillis()
        if (!now && t - lastSaved < 5_000) return
        lastSaved = t
        scope.launch {
            if (settings?.current()?.playHistory == false) return@launch
            history?.save(key, s.title, s.positionMs, s.durationMs, thumbnail = s.artwork, uploader = s.subtitle)
        }
    }

    fun stop() {
        saveProgress()
        historyKey = null
        currentUrl = null
        currentAudioUrl = null
        stopProcesses()
        frame = null
        _state.update { DesktopPlayback(volume = it.volume, muted = it.muted) }
    }

    fun release() {
        historyKey?.let { key ->
            val s = _state.value
            if (s.positionMs > 0) runCatching { kotlinx.coroutines.runBlocking { history?.save(key, s.title, s.positionMs, s.durationMs) } }
        }
        stopProcesses()
    }

    private companion object {
        const val TAG = "DesktopPlayer"
    }
}
