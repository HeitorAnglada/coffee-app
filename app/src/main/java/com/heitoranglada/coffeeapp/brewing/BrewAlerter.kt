package com.heitoranglada.coffeeapp.brewing

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.heitoranglada.coffeeapp.domain.Cue
import com.heitoranglada.coffeeapp.domain.CueKind
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

enum class VoiceStatus { UNKNOWN, READY, UNAVAILABLE }

/**
 * Voz, bipe e vibração do preparo. Usa o volume de mídia e, enquanto fala, abaixa a música que
 * estiver tocando. A voz é a do próprio Android: sem português instalado, ficam o bipe e a vibração.
 */
class BrewAlerter(private val context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(attributes).build()

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Vibrator::class.java)
    }

    private var tts: TextToSpeech? = null
    private var tone: ToneGenerator? = null

    private val _voice = MutableStateFlow(VoiceStatus.UNKNOWN)
    val voice: StateFlow<VoiceStatus> = _voice.asStateFlow()

    /** Volume de mídia no zero: nem voz nem bipe vão sair. */
    val isMuted: Boolean get() = audio?.getStreamVolume(AudioManager.STREAM_MUSIC) == 0

    /** Liga a voz com antecedência: ela leva um instante para ficar pronta. */
    fun prepare() {
        if (tts != null) return
        tts = TextToSpeech(context) { status ->
            val engine = tts
            val ok = status == TextToSpeech.SUCCESS && engine != null &&
                engine.setLanguage(Locale("pt", "BR")) >= TextToSpeech.LANG_AVAILABLE
            _voice.value = if (ok) VoiceStatus.READY else VoiceStatus.UNAVAILABLE
            if (ok) {
                engine?.setAudioAttributes(attributes)
                engine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) = Unit
                    override fun onDone(id: String?) = releaseFocus()

                    @Deprecated("Deprecated in Java")
                    override fun onError(id: String?) = releaseFocus()
                    override fun onStop(id: String?, interrupted: Boolean) = Unit
                })
            }
        }
    }

    private fun releaseFocus() {
        audio?.abandonAudioFocusRequest(focus)
    }

    fun play(cue: Cue, settings: AlertSettings) {
        if (settings.vibrate) vibrate(cue.kind)
        if (settings.beep) beep(cue.kind)
        if (settings.voice) cue.speech?.let(::speak)
    }

    private fun speak(text: String) {
        if (_voice.value != VoiceStatus.READY) return
        audio?.requestAudioFocus(focus)
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle.EMPTY, "bloombrew")
    }

    private fun beep(kind: CueKind) {
        // O gerador de tons falha em alguns aparelhos quando o áudio está ocupado; o preparo segue.
        runCatching {
            val t = tone ?: ToneGenerator(AudioManager.STREAM_MUSIC, ToneGenerator.MAX_VOLUME).also { tone = it }
            when (kind) {
                CueKind.PREPARE -> Unit
                CueKind.COUNT -> t.startTone(ToneGenerator.TONE_DTMF_5, 110)
                CueKind.GO -> t.startTone(ToneGenerator.TONE_DTMF_D, 450)
                CueKind.TARGET -> t.startTone(ToneGenerator.TONE_PROP_BEEP2, 500)
            }
        }
    }

    private fun vibrate(kind: CueKind) {
        val v = vibrator?.takeIf { it.hasVibrator() } ?: return
        val timings = when (kind) {
            CueKind.PREPARE -> longArrayOf(0, 160, 100, 160)
            CueKind.COUNT -> longArrayOf(0, 90)
            CueKind.GO -> longArrayOf(0, 700)
            CueKind.TARGET -> longArrayOf(0, 350, 150, 350)
        }
        val strength = IntArray(timings.size) { if (it % 2 == 1) 255 else 0 }
        val effect = if (v.hasAmplitudeControl()) VibrationEffect.createWaveform(timings, strength, -1) else VibrationEffect.createWaveform(timings, -1)
        // "Alarme" deixa a vibração passar com a tela apagada e com o toque no silencioso.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
        }
    }

    /** "Ouvir um exemplo". */
    suspend fun demo(settings: AlertSettings) {
        play(Cue(0, CueKind.PREPARE, "Prepare a chaleira. Até 200 gramas."), settings)
        delay(if (settings.voice) 2_600 else 700)
        repeat(3) {
            play(Cue(0, CueKind.COUNT), settings)
            delay(1_000)
        }
        play(Cue(0, CueKind.GO, "Despeje agora."), settings)
    }

    /** Solta o que está preso ao áudio quando não há preparo. */
    fun release() {
        tone?.release()
        tone = null
        tts?.shutdown()
        tts = null
        _voice.value = VoiceStatus.UNKNOWN
        releaseFocus()
    }
}
