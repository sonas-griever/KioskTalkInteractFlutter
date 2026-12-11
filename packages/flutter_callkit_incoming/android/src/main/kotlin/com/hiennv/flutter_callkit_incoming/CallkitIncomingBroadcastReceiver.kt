package com.hiennv.flutter_callkit_incoming

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Log

class CallkitIncomingBroadcastReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "CallkitIncomingReceiver"
        var silenceEvents = false
        private var suppressedId = ""
        private var suppressedUntil = 0L

        private fun markSuppressed(data: Bundle) {
            suppressedId = data.getString(CallkitConstants.EXTRA_CALLKIT_ID, "") ?: ""
            suppressedUntil = android.os.SystemClock.elapsedRealtime() + 5000
        }

        fun isSuppressed(data: Bundle): Boolean {
            if (android.os.SystemClock.elapsedRealtime() > suppressedUntil) return false
            val id = data.getString(CallkitConstants.EXTRA_CALLKIT_ID, "") ?: ""
            return suppressedId.isNotEmpty() && (id.isEmpty() || id == suppressedId)
        }

        fun rememberNow(context: Context, data: Bundle?) {
            val prefs = context.getSharedPreferences("kiosk_talk_ignore", Context.MODE_PRIVATE)
            val editor = prefs.edit()
            editor.putLong("ignoredAt", System.currentTimeMillis())
            if (data != null) {
                markSuppressed(data)
                val ids = HashSet(prefs.getStringSet("ids", emptySet()) ?: emptySet())
                val merchants = HashSet(prefs.getStringSet("merchants", emptySet()) ?: emptySet())
                fun keep(value: String?) {
                    val text = value?.trim().orEmpty()
                    if (text.isNotEmpty()) merchants.add(text)
                }
                val id = data.getString(CallkitConstants.EXTRA_CALLKIT_ID, "")?.trim().orEmpty()
                if (id.isNotEmpty()) {
                    ids.add(id)
                    editor.putString("lastIgnoredId", id)
                }
                keep(id)
                val extra = data.getSerializable(CallkitConstants.EXTRA_CALLKIT_EXTRA) as? Map<*, *>
                keep(extra?.get("merchantNo")?.toString())
                keep(extra?.get("callId")?.toString())
                while (ids.size > 40) ids.remove(ids.iterator().next())
                editor.putStringSet("ids", ids)
                editor.putStringSet("merchants", merchants)
            }
            editor.commit()
            Log.i(TAG, "ignore remembered")
        }

        fun blocksDecline(context: Context, data: Bundle): Boolean {
            if (isSuppressed(data) || merchantIgnored(context, data)) return true
            val prefs = context.getSharedPreferences("kiosk_talk_ignore", Context.MODE_PRIVATE)
            val id = data.getString(CallkitConstants.EXTRA_CALLKIT_ID, "")?.trim().orEmpty()
            if (id.isNotEmpty() && prefs.getStringSet("ids", emptySet())?.contains(id) == true) return true
            val at = prefs.getLong("ignoredAt", 0L)
            return System.currentTimeMillis() - at in 0..8000
        }

        fun merchantIgnored(context: Context, data: Bundle): Boolean {
            val prefs = context.getSharedPreferences("kiosk_talk_ignore", Context.MODE_PRIVATE)
            val saved = prefs.getStringSet("merchants", emptySet()) ?: emptySet()
            if (saved.isEmpty()) return false
            val merchant = merchantFrom(data)
            if (merchant.isNotEmpty() && saved.contains(merchant)) return true
            val handle = data.getString(CallkitConstants.EXTRA_CALLKIT_HANDLE, "")?.trim().orEmpty()
            if (handle.isNotEmpty() && saved.contains(handle)) return true
            val id = data.getString(CallkitConstants.EXTRA_CALLKIT_ID, "")?.trim().orEmpty()
            return id.isNotEmpty() && saved.contains(id)
        }

        private fun merchantFrom(data: Bundle): String {
            val extra = data.getSerializable(CallkitConstants.EXTRA_CALLKIT_EXTRA) as? Map<*, *>
            val fromExtra = extra?.get("merchantNo")?.toString()?.trim().orEmpty()
            return fromExtra.ifEmpty { data.getString(CallkitConstants.EXTRA_CALLKIT_HANDLE, "")?.trim().orEmpty() }
        }

        fun getIntent(context: Context, action: String, data: Bundle?) =
            Intent(context, CallkitIncomingBroadcastReceiver::class.java).apply {
                this.action = "${context.packageName}.${action}"
                putExtra(CallkitConstants.EXTRA_CALLKIT_INCOMING_DATA, data)
            }

        fun getIntentIncoming(context: Context, data: Bundle?) =
            Intent(context, CallkitIncomingBroadcastReceiver::class.java).apply {
                action = "${context.packageName}.${CallkitConstants.ACTION_CALL_INCOMING}"
                putExtra(CallkitConstants.EXTRA_CALLKIT_INCOMING_DATA, data)
            }

        fun getIntentStart(context: Context, data: Bundle?) =
            Intent(context, CallkitIncomingBroadcastReceiver::class.java).apply {
                action = "${context.packageName}.${CallkitConstants.ACTION_CALL_START}"
                putExtra(CallkitConstants.EXTRA_CALLKIT_INCOMING_DATA, data)
            }

        fun getIntentAccept(context: Context, data: Bundle?) =
            Intent(context, CallkitIncomingBroadcastReceiver::class.java).apply {
                action = "${context.packageName}.${CallkitConstants.ACTION_CALL_ACCEPT}"
                putExtra(CallkitConstants.EXTRA_CALLKIT_INCOMING_DATA, data)
            }

        fun getIntentDecline(context: Context, data: Bundle?) =
            Intent(context, CallkitIncomingBroadcastReceiver::class.java).apply {
                action = "${context.packageName}.${CallkitConstants.ACTION_CALL_DECLINE}"
                this.data = android.net.Uri.parse("kiosk-talk://decline/${data?.getString(CallkitConstants.EXTRA_CALLKIT_ID, "") ?: ""}")
                putExtra(CallkitConstants.EXTRA_CALLKIT_INCOMING_DATA, data)
            }

        fun getIntentIgnore(context: Context, data: Bundle?) =
            Intent(context, CallkitIncomingBroadcastReceiver::class.java).apply {
                action = "${context.packageName}.${CallkitConstants.ACTION_CALL_IGNORE}"
                this.data = android.net.Uri.parse("kiosk-talk://ignore/${data?.getString(CallkitConstants.EXTRA_CALLKIT_ID, "") ?: ""}")
                putExtra(CallkitConstants.EXTRA_CALLKIT_INCOMING_DATA, data)
                putExtra("kioskTalkIgnored", true)
            }

        fun getIntentEnded(context: Context, data: Bundle?) =
            Intent(context, CallkitIncomingBroadcastReceiver::class.java).apply {
                action = "${context.packageName}.${CallkitConstants.ACTION_CALL_ENDED}"
                putExtra(CallkitConstants.EXTRA_CALLKIT_INCOMING_DATA, data)
            }

        fun getIntentTimeout(context: Context, data: Bundle?) =
            Intent(context, CallkitIncomingBroadcastReceiver::class.java).apply {
                action = "${context.packageName}.${CallkitConstants.ACTION_CALL_TIMEOUT}"
                putExtra(CallkitConstants.EXTRA_CALLKIT_INCOMING_DATA, data)
            }

        fun getIntentCallback(context: Context, data: Bundle?) =
            Intent(context, CallkitIncomingBroadcastReceiver::class.java).apply {
                action = "${context.packageName}.${CallkitConstants.ACTION_CALL_CALLBACK}"
                putExtra(CallkitConstants.EXTRA_CALLKIT_INCOMING_DATA, data)
            }

        fun getIntentHeldByCell(context: Context, data: Bundle?) =
            Intent(context, CallkitIncomingBroadcastReceiver::class.java).apply {
                action = "${context.packageName}.${CallkitConstants.ACTION_CALL_HELD}"
                putExtra(CallkitConstants.EXTRA_CALLKIT_INCOMING_DATA, data)
            }

        fun getIntentUnHeldByCell(context: Context, data: Bundle?) =
            Intent(context, CallkitIncomingBroadcastReceiver::class.java).apply {
                action = "${context.packageName}.${CallkitConstants.ACTION_CALL_UNHELD}"
                putExtra(CallkitConstants.EXTRA_CALLKIT_INCOMING_DATA, data)
            }

        fun getIntentConnected(context: Context, data: Bundle?) =
            Intent(context, CallkitIncomingBroadcastReceiver::class.java).apply {
                action = "${context.packageName}.${CallkitConstants.ACTION_CALL_CONNECTED}"
                putExtra(CallkitConstants.EXTRA_CALLKIT_INCOMING_DATA, data)
            }
    }

    private val callkitNotificationManager: CallkitNotificationManager? = FlutterCallkitIncomingPlugin.getInstance()?.getCallkitNotificationManager()


    @SuppressLint("MissingPermission")
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val data = intent.extras?.getBundle(CallkitConstants.EXTRA_CALLKIT_INCOMING_DATA) ?: return
        when (action) {
            "${context.packageName}.${CallkitConstants.ACTION_CALL_INCOMING}" -> {
                try {
                    callkitNotificationManager?.showIncomingNotification(data)
                    sendEventFlutter(CallkitConstants.ACTION_CALL_INCOMING, data)
                    addCall(context, Data.fromBundle(data))
                } catch (error: Exception) {
                    Log.e(TAG, null, error)
                }
            }

            "${context.packageName}.${CallkitConstants.ACTION_CALL_START}" -> {
                try {
                    // start service and show ongoing call when call is accepted
                    CallkitNotificationService.startServiceWithAction(
                        context,
                        CallkitConstants.ACTION_CALL_START,
                        data
                    )
                    sendEventFlutter(CallkitConstants.ACTION_CALL_START, data)
                    addCall(context, Data.fromBundle(data), true)
                } catch (error: Exception) {
                    Log.e(TAG, null, error)
                }
            }

            "${context.packageName}.${CallkitConstants.ACTION_CALL_ACCEPT}" -> {
                try {
                    // start service and show ongoing call when call is accepted
                    CallkitNotificationService.startServiceWithAction(
                        context,
                        CallkitConstants.ACTION_CALL_ACCEPT,
                        data
                    )
                    sendEventFlutter(CallkitConstants.ACTION_CALL_ACCEPT, data)
                    addCall(context, Data.fromBundle(data), true)
                } catch (error: Exception) {
                    Log.e(TAG, null, error)
                }
            }

            "${context.packageName}.${CallkitConstants.ACTION_CALL_IGNORE}" -> {
                try {
                    onIgnored(context, data)
                } catch (error: Exception) {
                    Log.e(TAG, null, error)
                }
            }

            "${context.packageName}.${CallkitConstants.ACTION_CALL_DECLINE}" -> {
                try {
                    val ignored = data.getBoolean("kioskTalkIgnored", false) || intent.getBooleanExtra("kioskTalkIgnored", false)
                    if (ignored) {
                        onIgnored(context, data)
                    } else if (blocksDecline(context, data)) {
                        Log.i(TAG, "decline blocked")
                        stopAppRing()
                        removeCall(context, Data.fromBundle(data))
                    } else {
                        val appContext = context.applicationContext
                        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                            if (blocksDecline(appContext, data)) {
                                Log.i(TAG, "decline blocked after wait")
                                stopAppRing()
                                return@postDelayed
                            }
                            Log.i(TAG, "decline forward")
                            clearIncoming(appContext, data)
                            sendEventFlutter(CallkitConstants.ACTION_CALL_DECLINE, data)
                            removeCall(appContext, Data.fromBundle(data))
                        }, 400)
                    }
                } catch (error: Exception) {
                    Log.e(TAG, null, error)
                }
            }

            "${context.packageName}.${CallkitConstants.ACTION_CALL_ENDED}" -> {
                try {
                    // clear notification and stop service
                    callkitNotificationManager?.clearIncomingNotification(data, false)
                    CallkitNotificationService.stopService(context)
                    sendEventFlutter(CallkitConstants.ACTION_CALL_ENDED, data)
                    removeCall(context, Data.fromBundle(data))
                } catch (error: Exception) {
                    Log.e(TAG, null, error)
                }
            }

            "${context.packageName}.${CallkitConstants.ACTION_CALL_TIMEOUT}" -> {
                try {
                    if (blocksDecline(context, data)) {
                        removeCall(context, Data.fromBundle(data))
                    } else {
                        callkitNotificationManager?.clearIncomingNotification(data, false)
                        callkitNotificationManager?.showMissCallNotification(data)
                        sendEventFlutter(CallkitConstants.ACTION_CALL_TIMEOUT, data)
                        removeCall(context, Data.fromBundle(data))
                    }
                } catch (error: Exception) {
                    Log.e(TAG, null, error)
                }
            }

            "${context.packageName}.${CallkitConstants.ACTION_CALL_CONNECTED}" -> {
                try {
                    // update notification on going connected
                    callkitNotificationManager?.showOngoingCallNotification(data, true)
                    sendEventFlutter(CallkitConstants.ACTION_CALL_CONNECTED, data)
                } catch (error: Exception) {
                    Log.e(TAG, null, error)
                }
            }

            "${context.packageName}.${CallkitConstants.ACTION_CALL_CALLBACK}" -> {
                try {
                    callkitNotificationManager?.clearMissCallNotification(data)
                    sendEventFlutter(CallkitConstants.ACTION_CALL_CALLBACK, data)
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                        val closeNotificationPanel = Intent(Intent.ACTION_CLOSE_SYSTEM_DIALOGS)
                        context.sendBroadcast(closeNotificationPanel)
                    }
                } catch (error: Exception) {
                    Log.e(TAG, null, error)
                }
            }
        }
    }

    private fun sendEventFlutter(event: String, data: Bundle) {
        if (silenceEvents) return

        val android = mapOf(
            "isCustomNotification" to data.getBoolean(
                CallkitConstants.EXTRA_CALLKIT_IS_CUSTOM_NOTIFICATION,
                false
            ),
            "isCustomSmallExNotification" to data.getBoolean(
                CallkitConstants.EXTRA_CALLKIT_IS_CUSTOM_SMALL_EX_NOTIFICATION,
                false
            ),
            "ringtonePath" to data.getString(CallkitConstants.EXTRA_CALLKIT_RINGTONE_PATH, ""),
            "backgroundColor" to data.getString(
                CallkitConstants.EXTRA_CALLKIT_BACKGROUND_COLOR,
                ""
            ),
            "backgroundUrl" to data.getString(CallkitConstants.EXTRA_CALLKIT_BACKGROUND_URL, ""),
            "actionColor" to data.getString(CallkitConstants.EXTRA_CALLKIT_ACTION_COLOR, ""),
            "textColor" to data.getString(CallkitConstants.EXTRA_CALLKIT_TEXT_COLOR, ""),
            "incomingCallNotificationChannelName" to data.getString(
                CallkitConstants.EXTRA_CALLKIT_INCOMING_CALL_NOTIFICATION_CHANNEL_NAME,
                ""
            ),
            "missedCallNotificationChannelName" to data.getString(
                CallkitConstants.EXTRA_CALLKIT_MISSED_CALL_NOTIFICATION_CHANNEL_NAME,
                ""
            ),
            "isImportant" to data.getBoolean(CallkitConstants.EXTRA_CALLKIT_IS_IMPORTANT, true),
            "isBot" to data.getBoolean(CallkitConstants.EXTRA_CALLKIT_IS_BOT, false),
        )
        val missedCallNotification = mapOf(
            "id" to data.getInt(CallkitConstants.EXTRA_CALLKIT_MISSED_CALL_ID),
            "showNotification" to data.getBoolean(CallkitConstants.EXTRA_CALLKIT_MISSED_CALL_SHOW),
            "count" to data.getInt(CallkitConstants.EXTRA_CALLKIT_MISSED_CALL_COUNT),
            "subtitle" to data.getString(CallkitConstants.EXTRA_CALLKIT_MISSED_CALL_SUBTITLE),
            "callbackText" to data.getString(CallkitConstants.EXTRA_CALLKIT_MISSED_CALL_CALLBACK_TEXT),
            "isShowCallback" to data.getBoolean(CallkitConstants.EXTRA_CALLKIT_MISSED_CALL_CALLBACK_SHOW),
        )
        val callingNotification = mapOf(
            "id" to data.getString(CallkitConstants.EXTRA_CALLKIT_CALLING_ID),
            "showNotification" to data.getBoolean(CallkitConstants.EXTRA_CALLKIT_CALLING_SHOW),
            "subtitle" to data.getString(CallkitConstants.EXTRA_CALLKIT_CALLING_SUBTITLE),
            "callbackText" to data.getString(CallkitConstants.EXTRA_CALLKIT_CALLING_HANG_UP_TEXT),
            "isShowCallback" to data.getBoolean(CallkitConstants.EXTRA_CALLKIT_CALLING_HANG_UP_SHOW),
        )
        val forwardData = mapOf(
            "id" to data.getString(CallkitConstants.EXTRA_CALLKIT_ID, ""),
            "nameCaller" to data.getString(CallkitConstants.EXTRA_CALLKIT_NAME_CALLER, ""),
            "avatar" to data.getString(CallkitConstants.EXTRA_CALLKIT_AVATAR, ""),
            "number" to data.getString(CallkitConstants.EXTRA_CALLKIT_HANDLE, ""),
            "type" to data.getInt(CallkitConstants.EXTRA_CALLKIT_TYPE, 0),
            "duration" to data.getLong(CallkitConstants.EXTRA_CALLKIT_DURATION, 0L),
            "textAccept" to data.getString(CallkitConstants.EXTRA_CALLKIT_TEXT_ACCEPT, ""),
            "textDecline" to data.getString(CallkitConstants.EXTRA_CALLKIT_TEXT_DECLINE, ""),
            "extra" to data.getSerializable(CallkitConstants.EXTRA_CALLKIT_EXTRA),
            "missedCallNotification" to missedCallNotification,
            "callingNotification" to callingNotification,
            "android" to android
        )
        FlutterCallkitIncomingPlugin.sendEvent(event, forwardData)
    }

    private fun clearIncoming(context: Context, data: Bundle) {
        val manager = callkitNotificationManager
        if (manager != null) {
            manager.clearIncomingNotification(data, false)
            return
        }
        val id = data.getString(CallkitConstants.EXTRA_CALLKIT_ID, "callkit_incoming").hashCode()
        val notification = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notification.cancel(id)
        context.sendBroadcast(CallkitIncomingActivity.getIntentEnded(context, false))
    }

    private fun stopAppRing() {
        try {
            Class.forName("com.sonas.kiosktalk.incoming_ring.IncomingRingBridge")
                .getDeclaredMethod("stop")
                .invoke(null)
        } catch (_: Exception) {
        }
    }

    private fun onIgnored(context: Context, data: Bundle) {
        rememberNow(context, data)
        stopAppRing()
        clearIncoming(context, data)
        sendEventFlutter(CallkitConstants.ACTION_CALL_CUSTOM, data)
        removeCall(context, Data.fromBundle(data))
    }
}