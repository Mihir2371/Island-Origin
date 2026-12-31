package com.mn.island

import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings
import org.json.JSONObject

class IslandSystemEventMonitor(private val context:Context) {
    private var registered=false
    private val receiver=object:BroadcastReceiver(){
        override fun onReceive(c:Context,i:Intent){val a=i.action?:return;val v=JSONObject()
            when(a){
                Intent.ACTION_POWER_CONNECTED->{v.put("connected",true);PackRuntime.dispatch(c,"battery.charging.started",v)}
                Intent.ACTION_POWER_DISCONNECTED->{v.put("connected",false);PackRuntime.dispatch(c,"battery.charging.stopped",v)}
                Intent.ACTION_BATTERY_LOW->PackRuntime.dispatch(c,"battery.low",v)
                Intent.ACTION_BATTERY_OKAY->PackRuntime.dispatch(c,"battery.okay",v)
                Intent.ACTION_SCREEN_ON->PackRuntime.dispatch(c,"device.screen.on",v)
                Intent.ACTION_SCREEN_OFF->PackRuntime.dispatch(c,"device.screen.off",v)
                Intent.ACTION_AIRPLANE_MODE_CHANGED->{v.put("enabled",Settings.Global.getInt(c.contentResolver,Settings.Global.AIRPLANE_MODE_ON,0)==1);PackRuntime.dispatch(c,"connectivity.airplane.changed",v)}
                WifiManager.WIFI_STATE_CHANGED_ACTION->{val s=i.getIntExtra(WifiManager.EXTRA_WIFI_STATE,-1);v.put("enabled",s==WifiManager.WIFI_STATE_ENABLED);v.put("state",s);PackRuntime.dispatch(c,"connectivity.wifi.changed",v)}
                BluetoothAdapter.ACTION_STATE_CHANGED->{val s=i.getIntExtra(BluetoothAdapter.EXTRA_STATE,-1);v.put("enabled",s==BluetoothAdapter.STATE_ON);v.put("state",s);PackRuntime.dispatch(c,"connectivity.bluetooth.changed",v)}
                Intent.ACTION_HEADSET_PLUG->{v.put("connected",i.getIntExtra("state",0)==1);PackRuntime.dispatch(c,"audio.headset.changed",v)}
                AudioManager.RINGER_MODE_CHANGED_ACTION->{v.put("mode",i.getIntExtra(AudioManager.EXTRA_RINGER_MODE,-1));PackRuntime.dispatch(c,"audio.ringer.changed",v)}
                "android.hardware.usb.action.USB_DEVICE_ATTACHED"->PackRuntime.dispatch(c,"usb.connected",v)
                "android.hardware.usb.action.USB_DEVICE_DETACHED"->PackRuntime.dispatch(c,"usb.disconnected",v)
                Intent.ACTION_PACKAGE_ADDED,Intent.ACTION_PACKAGE_REMOVED,Intent.ACTION_PACKAGE_REPLACED->{val p=i.data?.schemeSpecificPart.orEmpty();v.put("package",p);val e=when(a){Intent.ACTION_PACKAGE_ADDED->"application.installed";Intent.ACTION_PACKAGE_REMOVED->"application.uninstalled";else->"application.updated"};PackRuntime.dispatch(c,e,v)}
                Intent.ACTION_TIME_CHANGED,Intent.ACTION_TIMEZONE_CHANGED->PackRuntime.dispatch(c,"system.time.changed",v)
            }
        }
    }
    private val network=object:ConnectivityManager.NetworkCallback(){
        override fun onAvailable(n:Network){send(true)}
        override fun onLost(n:Network){send(false)}
        private fun send(ok:Boolean){val v=JSONObject().put("connected",ok);PackRuntime.dispatch(context,"network.connectivity.changed",v);PackRuntime.dispatch(context,if(ok)"network.connected" else "network.disconnected",v)}
    }
    fun start(){if(registered)return
        val f=IntentFilter().apply{listOf(Intent.ACTION_POWER_CONNECTED,Intent.ACTION_POWER_DISCONNECTED,Intent.ACTION_BATTERY_LOW,Intent.ACTION_BATTERY_OKAY,Intent.ACTION_SCREEN_ON,Intent.ACTION_SCREEN_OFF,Intent.ACTION_AIRPLANE_MODE_CHANGED,WifiManager.WIFI_STATE_CHANGED_ACTION,BluetoothAdapter.ACTION_STATE_CHANGED,Intent.ACTION_HEADSET_PLUG,AudioManager.RINGER_MODE_CHANGED_ACTION,"android.hardware.usb.action.USB_DEVICE_ATTACHED","android.hardware.usb.action.USB_DEVICE_DETACHED",Intent.ACTION_TIME_CHANGED,Intent.ACTION_TIMEZONE_CHANGED).forEach{addAction(it)}}
        val pf=IntentFilter().apply{addAction(Intent.ACTION_PACKAGE_ADDED);addAction(Intent.ACTION_PACKAGE_REMOVED);addAction(Intent.ACTION_PACKAGE_REPLACED);addDataScheme("package")}
        if(Build.VERSION.SDK_INT>=33){context.registerReceiver(receiver,f,Context.RECEIVER_NOT_EXPORTED);context.registerReceiver(receiver,pf,Context.RECEIVER_EXPORTED)}
        else{@Suppress("DEPRECATION") context.registerReceiver(receiver,f);@Suppress("DEPRECATION") context.registerReceiver(receiver,pf)}
        val cm=context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        try{cm.registerNetworkCallback(NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(),network)}catch(_:Exception){}
        registered=true
    }
    fun stop(){if(!registered)return;try{context.unregisterReceiver(receiver)}catch(_:Exception){};try{(context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).unregisterNetworkCallback(network)}catch(_:Exception){};registered=false}
}
