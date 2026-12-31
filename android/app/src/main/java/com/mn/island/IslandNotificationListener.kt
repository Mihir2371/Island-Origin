package com.mn.island

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import org.json.JSONObject
import java.util.Locale

class IslandNotificationListener:NotificationListenerService(){
 override fun onNotificationPosted(s:StatusBarNotification){
  val e=s.notification.extras;val title=e.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty();val text=e.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
  val v=JSONObject().put("package",s.packageName).put("title",title).put("text",text).put("id",s.id).put("ongoing",s.isOngoing).put("category",s.notification.category.orEmpty()).put("timestamp",s.notification.`when`)
  PackRuntime.dispatch(this,"notification.posted",v)
  val pkg=s.packageName.lowercase(Locale.ROOT);val content=(title+" "+text).lowercase(Locale.ROOT);val clock=pkg.contains("clock")
  if(clock&&(content.contains("timer")||content.contains("countdown")||s.isOngoing))PackRuntime.dispatch(this,"timer.notification.changed",v)
  if(clock&&(content.contains("stopwatch")||content.contains("stop watch")))PackRuntime.dispatch(this,"stopwatch.notification.changed",v)
  if(s.notification.category==Notification.CATEGORY_CALL) {
   PackRuntime.dispatch(this,"call.notification.changed",v)
   val systemCallPackages = setOf("com.android.phone","com.android.server.telecom","com.android.incallui","com.google.android.dialer")
   if (!systemCallPackages.contains(pkg)) PackRuntime.dispatch(this,"call.voip.notification.posted",v)
  }
  if(s.notification.category==Notification.CATEGORY_TRANSPORT||content.contains("playing")||content.contains("paused"))PackRuntime.dispatch(this,"media.notification.changed",v)
 }
 override fun onNotificationRemoved(s:StatusBarNotification){
  val v=JSONObject().put("package",s.packageName).put("id",s.id)
  PackRuntime.dispatch(this,"notification.removed",v)
  if(s.notification.category==Notification.CATEGORY_CALL) PackRuntime.dispatch(this,"call.voip.notification.removed",v)
 }
}
