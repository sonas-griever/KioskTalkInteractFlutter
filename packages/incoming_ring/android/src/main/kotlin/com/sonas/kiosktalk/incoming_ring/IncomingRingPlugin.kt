package com.sonas.kiosktalk.incoming_ring

import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import io.flutter.embedding.engine.plugins.FlutterPlugin
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel

private const val FALLBACK_ID = 7101

class IncomingRingPlugin : FlutterPlugin, MethodChannel.MethodCallHandler {
    private lateinit var channel: MethodChannel
    private lateinit var context: Context

    override fun onAttachedToEngine(binding: FlutterPlugin.FlutterPluginBinding) {
        context = binding.applicationContext
        channel = MethodChannel(binding.binaryMessenger, "kiosk_talk/incoming_ring")
        channel.setMethodCallHandler(this)
        repairCallkit(context)
    }

    override fun onDetachedFromEngine(binding: FlutterPlugin.FlutterPluginBinding) {
        channel.setMethodCallHandler(null)
    }

    override fun onMethodCall(call: MethodCall, result: MethodChannel.Result) {
        when (call.method) {
            "prepare" -> {
                repairCallkit(context)
                result.success(null)
            }
            "start" -> {
                val args = call.arguments as? Map<*, *>
                Ring.start(context, args?.get("tone") == true)
                result.success(null)
            }
            "stop" -> {
                Ring.stop()
                result.success(null)
            }
            "takeIgnored" -> {
                val prefs = context.getSharedPreferences("kiosk_talk_ignore", Context.MODE_PRIVATE)
                val values = prefs.getStringSet("merchants", emptySet())?.toList() ?: emptyList()
                prefs.edit().remove("merchants").apply()
                result.success(values)
            }
            "declineBlocked" -> {
                val id = call.argument<String>("callId")?.trim().orEmpty()
                val prefs = context.getSharedPreferences("kiosk_talk_ignore", Context.MODE_PRIVATE)
                val known = id.isNotEmpty() && prefs.getStringSet("ids", emptySet())?.contains(id) == true
                val recent = System.currentTimeMillis() - prefs.getLong("ignoredAt", 0L) in 0..8000
                result.success(known || recent)
            }
            else -> result.notImplemented()
        }
    }
}

object IncomingRingBridge {
    fun stop() {
        Ring.stop()
    }
}

private object Ring {
    private val handler = Handler(Looper.getMainLooper())
    private var app: Context? = null
    private var vibrator: Vibrator? = null
    private var tone: Ringtone? = null
    private var player: MediaPlayer? = null
    private var focus: AudioFocusRequest? = null
    private var savedMusicVolume: Int? = null
    private var ringing = false
    private val pulse = object : Runnable {
        override fun run() {
            val context = app
            if (!ringing || context == null) return
            buzz(context)
            handler.postDelayed(this, 1400)
        }
    }
    private val replay = object : Runnable {
        override fun run() {
            if (!ringing) return
            val current = tone
            if (current != null && !current.isPlaying) current.play()
            handler.postDelayed(this, 1000)
        }
    }

    fun start(context: Context, withTone: Boolean) {
        ringing = true
        app = context.applicationContext
        handler.removeCallbacksAndMessages(null)
        tone?.stop()
        tone = null
        player?.run {
            setOnPreparedListener(null)
            try {
                stop()
            } catch (_: Exception) {
            }
            release()
        }
        player = null
        (app?.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)?.cancel(FALLBACK_ID)
        if (withTone) playTone(app!!)
        handler.post(pulse)
    }

    fun stop() {
        ringing = false
        handler.removeCallbacksAndMessages(null)
        vibrator?.cancel()
        vibrator = null
        tone?.stop()
        tone = null
        player?.run {
            setOnPreparedListener(null)
            try {
                stop()
            } catch (_: Exception) {
            }
            release()
        }
        player = null
        app?.let { context ->
            savedMusicVolume?.let { volume ->
                val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, volume, 0)
            }
            (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(FALLBACK_ID)
        }
        savedMusicVolume = null
        val context = app
        if (context != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            focus?.let { audio.abandonAudioFocusRequest(it) }
        }
        focus = null
    }

    private fun playTone(context: Context) {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE) ?: return
        val headset = headsetDevice(audio)
        if (headset == null && audio.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        val attributes = AudioAttributes.Builder()
            .setUsage(if (headset != null) AudioAttributes.USAGE_MEDIA else AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
            .setContentType(if (headset != null) AudioAttributes.CONTENT_TYPE_MUSIC else AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attributes)
                .build()
            focus = request
            audio.requestAudioFocus(request)
        }
        if (headset != null) {
            val music = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            val ring = audio.getStreamVolume(AudioManager.STREAM_RING)
            if (music == 0 && savedMusicVolume == null) {
                savedMusicVolume = music
                val maxMusic = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                val maxRing = audio.getStreamMaxVolume(AudioManager.STREAM_RING).coerceAtLeast(1)
                val lifted = if (ring > 0) {
                    (ring.toFloat() / maxRing * maxMusic).toInt()
                } else {
                    (maxMusic * 0.6f).toInt()
                }.coerceIn(1, maxMusic)
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, lifted, 0)
            }
            try {
                val media = MediaPlayer()
                media.setAudioAttributes(attributes)
                media.setDataSource(context.applicationContext, uri)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) media.setPreferredDevice(headset)
                media.isLooping = true
                media.setOnPreparedListener {
                    if (ringing) it.start()
                }
                media.prepareAsync()
                player = media
                return
            } catch (_: Exception) {
                player?.release()
                player = null
            }
            if (audio.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        }
        val next = RingtoneManager.getRingtone(context.applicationContext, uri) ?: return
        next.audioAttributes = attributes
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) next.isLooping = true
        next.play()
        tone = next
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) handler.postDelayed(replay, 1000)
    }

    private fun headsetDevice(audio: AudioManager): AudioDeviceInfo? {
        val outputs = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val order = intArrayOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_HEARING_AID,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
        )
        for (type in order) {
            val found = outputs.firstOrNull { it.isSink && it.type == type }
            if (found != null) return found
        }
        return null
    }

    private fun buzz(context: Context) {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (audio.ringerMode == AudioManager.RINGER_MODE_SILENT) return
        val motor = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            manager.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
        vibrator = motor
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            motor.vibrate(
                VibrationEffect.createOneShot(700, VibrationEffect.DEFAULT_AMPLITUDE),
                VibrationAttributes.createForUsage(VibrationAttributes.USAGE_RINGTONE),
            )
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            motor.vibrate(VibrationEffect.createOneShot(700, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            @Suppress("DEPRECATION")
            motor.vibrate(700)
        }
    }
}

private fun repairCallkit(context: Context) {
    try {
        val pluginClass = Class.forName("com.hiennv.flutter_callkit_incoming.FlutterCallkitIncomingPlugin")
        val companion = pluginClass.getDeclaredField("Companion").get(null)
        val plugin = companion.javaClass.getMethod("getInstance").invoke(companion) ?: return
        val app = context.applicationContext
        val contextField = pluginClass.getDeclaredField("context").apply { isAccessible = true }
        val managerField = pluginClass.getDeclaredField("callkitNotificationManager").apply { isAccessible = true }
        val soundField = pluginClass.getDeclaredField("callkitSoundPlayerManager").apply { isAccessible = true }
        if (contextField.get(plugin) == null) contextField.set(plugin, app)
        if (managerField.get(plugin) == null) {
            val soundClass = Class.forName("com.hiennv.flutter_callkit_incoming.CallkitSoundPlayerManager")
            val managerClass = Class.forName("com.hiennv.flutter_callkit_incoming.CallkitNotificationManager")
            val sound = soundClass.getConstructor(Context::class.java).newInstance(app)
            soundField.set(plugin, sound)
            managerField.set(plugin, managerClass.getConstructor(Context::class.java, soundClass).newInstance(app, sound))
        }
    } catch (_: Exception) {
    }
}

