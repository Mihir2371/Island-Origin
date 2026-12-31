package com.mn.island
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import org.json.JSONObject

class IslandCallStateMonitor(private val c:Context){
 private val tm=c.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
 private var active=false
 private fun allowed()=c.checkSelfPermission(Manifest.permission.READ_PHONE_STATE)==PackageManager.PERMISSION_GRANTED
 private fun publish(s:Int){val state=when(s){TelephonyManager.CALL_STATE_RINGING->"ringing";TelephonyManager.CALL_STATE_OFFHOOK->"active";else->"idle"}
  PackRuntime.dispatch(c,"call.phone.state.changed",JSONObject().put("state",state).put("ringing",s==TelephonyManager.CALL_STATE_RINGING).put("active",s==TelephonyManager.CALL_STATE_OFFHOOK))
 }
 @Suppress("DEPRECATION") private val old=object:PhoneStateListener(){override fun onCallStateChanged(state:Int,phoneNumber:String?){publish(state)}}
 private val modern by lazy{object:TelephonyCallback(),TelephonyCallback.CallStateListener{override fun onCallStateChanged(state:Int){publish(state)}}}
 fun start(){if(active||!allowed())return
  try{if(Build.VERSION.SDK_INT>=31)tm.registerTelephonyCallback(c.mainExecutor,modern) else @Suppress("DEPRECATION") tm.listen(old,PhoneStateListener.LISTEN_CALL_STATE)
   active=true;publish(tm.callState);ModuleLog.write(c,"Phone call-state listener active")
  }catch(e:Exception){ModuleLog.write(c,"Phone call-state listener unavailable: ${e.message}")}
 }
 fun stop(){if(!active)return
  try{if(Build.VERSION.SDK_INT>=31)tm.unregisterTelephonyCallback(modern) else @Suppress("DEPRECATION") tm.listen(old,PhoneStateListener.LISTEN_NONE)}catch(_:Exception){}
  active=false
 }
}