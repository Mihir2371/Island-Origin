package com.mn.island
import android.app.NotificationManager
import android.content.*
import android.database.ContentObserver
import android.hardware.camera2.CameraManager
import android.net.*
import android.nfc.NfcAdapter
import android.os.*
import android.provider.Settings
import android.bluetooth.BluetoothDevice
import android.net.wifi.WifiManager
import org.json.JSONObject

class IslandAdvancedEventMonitor(private val c: Context) {
 private var started=false
 private val cm=c.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
 private val nm=c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
 private val pm=c.getSystemService(Context.POWER_SERVICE) as PowerManager
 private fun send(e:String,v:JSONObject=JSONObject())=PackRuntime.dispatch(c,e,v)
 private val receiver=object:BroadcastReceiver(){override fun onReceive(ctx:Context,i:Intent){
  when(i.action){
   NfcAdapter.ACTION_ADAPTER_STATE_CHANGED->{val s=i.getIntExtra(NfcAdapter.EXTRA_ADAPTER_STATE,NfcAdapter.STATE_OFF);send("connectivity.nfc.changed",JSONObject().put("enabled",s==NfcAdapter.STATE_ON).put("state",s))}
   WifiManager.WIFI_AP_STATE_CHANGED_ACTION->{val s=i.getIntExtra(WifiManager.EXTRA_WIFI_STATE,-1);send("connectivity.hotspot.changed",JSONObject().put("enabled",s==13).put("state",s))}
   NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED->{val f=nm.currentInterruptionFilter;send("audio.dnd.changed",JSONObject().put("enabled",f!=NotificationManager.INTERRUPTION_FILTER_ALL).put("filter",f))}
   PowerManager.ACTION_POWER_SAVE_MODE_CHANGED->send("battery.saver.changed",JSONObject().put("enabled",pm.isPowerSaveMode))
   BluetoothDevice.ACTION_ACL_CONNECTED,BluetoothDevice.ACTION_ACL_DISCONNECTED->{
    @Suppress("DEPRECATION") val d=i.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
    send(if(i.action==BluetoothDevice.ACTION_ACL_CONNECTED)"bluetooth.device.connected" else "bluetooth.device.disconnected",JSONObject().put("name",d?.name.orEmpty()).put("address",d?.address.orEmpty()).put("bondState",d?.bondState?:-1))
   }
   "android.hardware.usb.action.USB_STATE"->{val connected=i.getBooleanExtra("connected",false);send("usb.state.changed",JSONObject().put("connected",connected).put("adb",i.getBooleanExtra("adb",false)))}
  }
 }}
 private val observer=object:ContentObserver(Handler(Looper.getMainLooper())){
  private var adb=-1;private var wifi=-1
  override fun onChange(selfChange:Boolean){
   val a=Settings.Global.getInt(c.contentResolver,Settings.Global.ADB_ENABLED,0)
   if(a!=adb){adb=a;send("developer.usb_debugging.changed",JSONObject().put("enabled",a==1))}
   val w=Settings.Global.getInt(c.contentResolver,"adb_wifi_enabled",0)
   if(w!=wifi){wifi=w;send("developer.wireless_debugging.changed",JSONObject().put("enabled",w==1))}
  }
 }
 private val network=object:ConnectivityManager.NetworkCallback(){
  override fun onAvailable(n:Network)=vpn()
  override fun onLost(n:Network)=vpn()
  override fun onCapabilitiesChanged(n:Network,caps:NetworkCapabilities)=vpn()
  private fun vpn(){val on=cm.allNetworks.any{cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN)==true};send("connectivity.vpn.changed",JSONObject().put("enabled",on))}
 }
 private val torch=object:CameraManager.TorchCallback(){override fun onTorchModeChanged(id:String,on:Boolean){send("device.flashlight.changed",JSONObject().put("enabled",on))}}
 fun start(){if(started)return
  val f=IntentFilter().apply{addAction(NfcAdapter.ACTION_ADAPTER_STATE_CHANGED);addAction(WifiManager.WIFI_AP_STATE_CHANGED_ACTION);addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED);addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED);addAction(BluetoothDevice.ACTION_ACL_CONNECTED);addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED);addAction("android.hardware.usb.action.USB_STATE")}
  if(Build.VERSION.SDK_INT>=33)c.registerReceiver(receiver,f,Context.RECEIVER_EXPORTED) else @Suppress("DEPRECATION") c.registerReceiver(receiver,f)
  c.contentResolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ADB_ENABLED),false,observer)
  c.contentResolver.registerContentObserver(Settings.Global.getUriFor("adb_wifi_enabled"),false,observer);observer.onChange(false)
  try{cm.registerNetworkCallback(NetworkRequest.Builder().clearCapabilities().build(),network)}catch(e:Exception){ModuleLog.write(c,"VPN monitor unavailable: ${e.message}")}
  try{(c.getSystemService(Context.CAMERA_SERVICE) as CameraManager).registerTorchCallback(torch,Handler(Looper.getMainLooper()))}catch(_:Exception){}
  send("battery.saver.changed",JSONObject().put("enabled",pm.isPowerSaveMode))
  started=true
 }
 fun stop(){if(!started)return
  try{c.unregisterReceiver(receiver)}catch(_:Exception){}
  try{c.contentResolver.unregisterContentObserver(observer)}catch(_:Exception){}
  try{cm.unregisterNetworkCallback(network)}catch(_:Exception){}
  try{(c.getSystemService(Context.CAMERA_SERVICE) as CameraManager).unregisterTorchCallback(torch)}catch(_:Exception){}
  started=false
 }
}