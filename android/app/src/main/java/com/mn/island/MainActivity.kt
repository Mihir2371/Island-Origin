package com.mn.island
import android.Manifest
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.*

class MainActivity:Activity(){
 private val prefs by lazy{getSharedPreferences("island_settings",MODE_PRIVATE)}
 private var enabled=false;private var expand=true;private var collapse=true;private var expandSec=2;private var collapseSec=5
 private lateinit var root:LinearLayout;private lateinit var status:TextView
 override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState);window.statusBarColor=Color.rgb(14,16,23);window.navigationBarColor=Color.rgb(14,16,23)
 enabled=prefs.getBoolean("overlay_enabled",false);expand=prefs.getBoolean("auto_expand",true);collapse=prefs.getBoolean("auto_collapse",true);expandSec=prefs.getInt("expand_delay",2).coerceIn(1,10);collapseSec=prefs.getInt("collapse_delay",5).coerceIn(1,10);buildUi()}
 override fun onResume(){super.onResume();status.text=if(Settings.canDrawOverlays(this))"Overlay permission granted" else "Overlay permission required";if(Settings.canDrawOverlays(this)&&enabled)startIsland()}
 private fun dp(v:Int)=(v*resources.displayMetrics.density).toInt()
 private fun label(s:String,size:Float=15f)=TextView(this).apply{text=s;textSize=size;setTextColor(Color.WHITE);setPadding(2,dp(5),2,dp(5))}
 private fun panel()=LinearLayout(this).apply{orientation=1;setPadding(dp(16),dp(12),dp(16),dp(12));setBackgroundColor(Color.rgb(31,34,44))}
 private fun button(s:String,fn:()->Unit)=Button(this).apply{text=s;setOnClickListener{fn()}}
 private fun buildUi(){root=LinearLayout(this).apply{orientation=1;setPadding(dp(18),dp(12),dp(18),dp(18));setBackgroundColor(Color.rgb(15,17,24))}
 val scroll=ScrollView(this);scroll.addView(root);setContentView(scroll);root.addView(label("● Island",25f));root.addView(label("A lightweight floating island for Android.",14f))
 val preview=panel().apply{gravity=Gravity.CENTER;addView(View(this@MainActivity).apply{background=android.graphics.drawable.GradientDrawable().apply{setColor(Color.BLACK);cornerRadius=dp(24).toFloat()};layoutParams=LinearLayout.LayoutParams(dp(174),dp(42))});addView(label("IPHONE 13-STYLE NOTCH",11f))};root.addView(preview)
 val run=panel();run.addView(label("Floating island",18f));status=label("");run.addView(status);run.addView(button("Grant overlay permission"){startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+packageName)))})
 run.addView(button(if(enabled)"Turn island off" else "Turn island on"){enabled=!enabled;prefs.edit().putBoolean("overlay_enabled",enabled).apply();if(enabled){if(Settings.canDrawOverlays(this))startIsland() else startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+packageName)))}else Island.stop(this);buildUi()});root.addView(run)
 val calls=panel();calls.addView(label("Cellular call detection",18f));calls.addView(label("Uses system call-state permission. No phone numbers or call logs are read.",13f));calls.addView(button("Allow call-state detection"){if(checkSelfPermission(Manifest.permission.READ_PHONE_STATE)!=0)requestPermissions(arrayOf(Manifest.permission.READ_PHONE_STATE),41)else Toast.makeText(this,"Permission already granted",0).show()});root.addView(calls)
 val behaviour=panel();behaviour.addView(label("Island behaviour",18f));behaviour.addView(check("Auto-expand",expand){expand=it;prefs.edit().putBoolean("auto_expand",it).apply();sync()});behaviour.addView(slider("Expand delay",expandSec){expandSec=it;prefs.edit().putInt("expand_delay",it).apply();sync()});behaviour.addView(check("Auto-collapse",collapse){collapse=it;prefs.edit().putBoolean("auto_collapse",it).apply();sync()});behaviour.addView(slider("Collapse delay",collapseSec){collapseSec=it;prefs.edit().putInt("collapse_delay",it).apply();sync()});root.addView(behaviour)
 val packs=panel();packs.addView(label("Module packs",18f));packs.addView(button("Manage module packs"){startActivity(Intent(this,PackManagerActivity::class.java))});root.addView(packs);root.addView(label("NATIVE ANDROID UI • NO COMPOSE",11f))}
 private fun check(s:String,v:Boolean,cb:(Boolean)->Unit)=CheckBox(this).apply{text=s;setTextColor(Color.WHITE);isChecked=v;setOnCheckedChangeListener{_,b->cb(b)}}
 private fun slider(s:String,v:Int,cb:(Int)->Unit)=LinearLayout(this).apply{orientation=1;val t=label(s+" · "+v+" sec",13f);addView(t);val seek=SeekBar(this@MainActivity).apply{max=9;progress=v-1};addView(seek);seek.setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{override fun onProgressChanged(b:SeekBar?,p:Int,u:Boolean){if(u){t.text=s+" · "+(p+1)+" sec";cb(p+1)}};override fun onStartTrackingTouch(b:SeekBar?){};override fun onStopTrackingTouch(b:SeekBar?){}})}
 private fun sync(){IslandDisplay.updateSettings(this,expand,collapse,expandSec,collapseSec)}
 private fun startIsland(){if(!Settings.canDrawOverlays(this))return;val d=resources.displayMetrics.density;Island.size((250*d).toInt(),(42*d).toInt());Island.position((8*d).toInt());Island.drawIPhone13Notch((250*d).toInt(),(42*d).toInt(),21*d,Color.BLACK);Island.start(this);sync()}
}
