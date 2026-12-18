package studio.pureblack.playback

import android.content.Context
import android.media.*
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import studio.pureblack.library.Track

data class OutputState(val route: String = "Системный вывод", val status: String = "Системный вывод", val detail: String = "",
    val device: DeviceSpecs? = null, val currentDevice: Boolean = false, val stream: String? = null)
data class DeviceSpecs(val name: String, val connection: String?, val rates: List<Int>, val pcm: List<String>, val channels: List<Int>)

internal fun rateKhz(hz: Int): String = java.math.BigDecimal.valueOf(hz.toLong(), 3).stripTrailingZeros().toPlainString()
private fun pcmName(encoding: Int) = when (encoding) {
    AudioFormat.ENCODING_PCM_8BIT -> "8 bit"
    AudioFormat.ENCODING_PCM_16BIT -> "16 bit"
    AudioFormat.ENCODING_PCM_24BIT_PACKED -> "24 bit"
    AudioFormat.ENCODING_PCM_32BIT -> "32 bit"
    AudioFormat.ENCODING_PCM_FLOAT -> "32 bit float"
    else -> null
}

private fun AudioDeviceInfo.specs(name: String): DeviceSpecs {
    val connection = when (type) {
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth A2DP"
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth SCO"
        AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER, AudioDeviceInfo.TYPE_BLE_BROADCAST -> "Bluetooth LE"
        AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_ACCESSORY -> "USB"
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Проводное"
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "Встроенное"
        AudioDeviceInfo.TYPE_HDMI, AudioDeviceInfo.TYPE_HDMI_ARC -> "HDMI"
        else -> null
    }
    return DeviceSpecs(productName.toString().ifBlank { name }, connection,
        sampleRates.filter { it > 0 }.distinct().sorted(), encodings.toList().mapNotNull(::pcmName).distinct(),
        channelCounts.filter { it > 0 }.distinct().sorted())
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class Route(private val context: Context, private val pause: () -> Unit) {
    private val audio = context.getSystemService(AudioManager::class.java)
    @Volatile private var sink: AudioTrack? = null
    private var lastUsb: Int? = null
    private var preferred: AudioDeviceInfo? = null
    private var lastDeviceId: Int? = null
    private var lastSpecs: DeviceSpecs? = null
    private var previous: List<Any?>? = null
    private var result = OutputState()
    private val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    private val callback = object : AudioDeviceCallback() {
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) {
            if (removed.any { it.id == lastDeviceId }) { lastDeviceId = null; lastSpecs = null }
            if (removed.any { it.id == lastUsb }) { lastUsb = null; pause() }
            previous = null
        }
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) { previous = null }
    }
    init { audio.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper())) }
    val renderers = object : DefaultRenderersFactory(context) {
        override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink {
            val builder = DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(true)
                .setAudioTrackProvider { config, attributes, session ->
                    DefaultAudioSink.AudioTrackProvider.DEFAULT.getAudioTrack(config, attributes, session).also { sink = it }
                }
            return builder.build()
        }
    }
    fun update(active: Boolean, t: Track?): OutputState {
        val track = sink
        val device = if (active) runCatching { track?.routedDevice }.getOrNull() else null
        val usb = device?.type in setOf(AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_ACCESSORY)
        if (active && lastUsb != null && device != null && device.id != lastUsb &&
            audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).none { it.id == lastUsb }) pause()
        if (device != null || !active) lastUsb = device?.id?.takeIf { usb }
        val route = when (device?.type) {
            null -> "Системный вывод"
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Динамик устройства"
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "Проводные наушники"
            else -> (if (usb) "USB · " else "") + device.productName
        }
        val format = if (active && track?.state == AudioTrack.STATE_INITIALIZED && track.playState == AudioTrack.PLAYSTATE_PLAYING)
            runCatching { track.format }.getOrNull() else null
        val key = listOf(device?.id, track, format, active, t?.uri)
        if (key == previous) return result
        previous = key
        result = when {
            !usb || device == null || track == null || format == null -> {
                clear()
                OutputState(route)
            }
            Build.VERSION.SDK_INT < 34 -> unavailable(route, "Для USB bit-perfect нужен Android 14 или новее")
            t == null -> unavailable(route, "Формат файла неизвестен")
            else -> runCatching { request(device, track, t, route) }
                .getOrElse { unavailable(route, "Система отклонила настройку микшера") }
        }
        if (device != null) {
            lastDeviceId = device.id
            lastSpecs = device.specs(route)
        }
        val stream = format?.let { f ->
            listOfNotNull(pcmName(f.encoding)?.let { "PCM · $it" },
                f.sampleRate.takeIf { it > 0 }?.let { "${rateKhz(it)} kHz" },
                f.channelCount.takeIf { it > 0 }?.let { "$it кан." }).joinToString(" · ").ifBlank { null }
        }
        result = result.copy(device = if (!active || device != null) lastSpecs else null,
            currentDevice = device != null, stream = stream)
        return result
    }
    private fun unavailable(route: String, detail: String): OutputState {
        clear()
        return OutputState(route, "Обычный USB-вывод", detail)
    }

    private fun requested(route: String) = OutputState(route, "Запрошен USB bit-perfect",
        "Android сохранил параметры микшера. Поток на ЦАПе не измерен.")
    @RequiresApi(34)
    private fun request(device: AudioDeviceInfo, track: AudioTrack, t: Track, route: String): OutputState {
        val enc = when (t.bits) { 16 -> AudioFormat.ENCODING_PCM_16BIT; 24 -> AudioFormat.ENCODING_PCM_24BIT_PACKED
            32 -> AudioFormat.ENCODING_PCM_32BIT; else -> return unavailable(route, "Разрядность не поддерживается") }
        val mask = when (t.channels) { 1 -> AudioFormat.CHANNEL_OUT_MONO; 2 -> AudioFormat.CHANNEL_OUT_STEREO
            else -> return unavailable(route, "Маска каналов не проверена") }
        val mixer = audio.getSupportedMixerAttributes(device).firstOrNull {
            it.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT && it.format.sampleRate == t.rate &&
                it.format.encoding == enc && it.format.channelMask == mask
        } ?: return unavailable(route, "ЦАП не предлагает bit-perfect для этого PCM-формата")
        if (track.format.encoding != enc || track.sampleRate != t.rate || track.format.channelMask != mask)
            return unavailable(route, "PCM на входе AudioTrack отличается от файла")
        if (preferred?.id == device.id && audio.getPreferredMixerAttributes(attrs, device) == mixer) {
            return requested(route)
        }
        clear()
        if (!audio.setPreferredMixerAttributes(attrs, device, mixer)) return unavailable(route, "Система отклонила запрос")
        preferred = device
        if (audio.getPreferredMixerAttributes(attrs, device) != mixer) {
            clear(); return unavailable(route, "Предпочтение микшера не сохранилось")
        }
        return requested(route)
    }
    private fun clear() {
        if (Build.VERSION.SDK_INT >= 34) preferred?.let { runCatching { audio.clearPreferredMixerAttributes(attrs, it) } }
        preferred = null
    }
    fun close() { audio.unregisterAudioDeviceCallback(callback); clear(); sink = null }
}

