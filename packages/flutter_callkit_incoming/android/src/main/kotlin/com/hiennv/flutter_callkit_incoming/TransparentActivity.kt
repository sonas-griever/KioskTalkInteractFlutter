package com.hiennv.flutter_callkit_incoming

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle

class TransparentActivity : Activity() {

    companion object {
        fun getIntent(context: Context, action: String, data: Bundle?): Intent {
            val intent = Intent(context, TransparentActivity::class.java)
            intent.action = action
            intent.putExtra("data", data)
            intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
            intent.addFlags(Intent.FLAG_ACTIVITY_NO_HISTORY)
            intent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            intent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            return intent
        }
    }


    override fun onStart() {
        super.onStart()
        setVisible(false)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val data = intent.getBundleExtra("data")
        val action = intent.action ?: ""
        if (action == CallkitConstants.ACTION_CALL_IGNORE || action.endsWith("ACTION_CALL_IGNORE")) {
            data?.putBoolean("kioskTalkIgnored", true)
            CallkitIncomingBroadcastReceiver.rememberNow(this, data)
            val broadcastIntent = CallkitIncomingBroadcastReceiver.getIntentIgnore(this, data)
            broadcastIntent.addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            sendBroadcast(broadcastIntent)
            finish()
            overridePendingTransition(0, 0)
            return
        }

        val broadcastIntent = CallkitIncomingBroadcastReceiver.getIntent(this, action, data)
        broadcastIntent.addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        sendBroadcast(broadcastIntent)

        val activityIntent = AppUtils.getAppIntent(this, intent.action, data)
        startActivity(activityIntent)

        finish()
        overridePendingTransition(0, 0)
    }
}
