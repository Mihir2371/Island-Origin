package com.mn.island
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.*
import android.graphics.Color
class PackManagerActivity:Activity(){
 private val pick=71;private lateinit var root:LinearLayout;private lateinit var msg:TextView
 override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState);val s=ScrollView(this);root=LinearLayout(this).apply{orientation=1;setPadding(24,18,24,18);setBackgroundColor(Color.rgb(16,18,25))};s.addView(root);setContentView(s);refresh()}
 private fun label(s:String,n:Float=15f)=TextView(this).apply{text=s;textSize=n;setTextColor(Color.WHITE);setPadding(2,7,2,7)}
 private fun btn(s:String,f:()->Unit)=Button(this).apply{text=s;setOnClickListener{f()}}
 private fun refresh(){root.removeAllViews();root.addView(label("Module packs",24f));root.addView(btn("Import pack (.zip)"){startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply{addCategory(Intent.CATEGORY_OPENABLE);type="application/zip"},pick)});root.addView(btn("Grant notification access"){startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))});msg=label("");root.addView(msg);root.addView(label("Installed packs",19f))
 val packs=PackStore.list(this);if(packs.isEmpty())root.addView(label("No packs installed yet."))
 packs.forEach{pack->val box=LinearLayout(this).apply{orientation=1;setPadding(14,10,14,10);setBackgroundColor(Color.rgb(31,34,44))};box.addView(label(pack.definition.name,18f));box.addView(label("v"+pack.definition.version+" · "+pack.definition.id,12f));box.addView(label(pack.definition.description.orEmpty(),13f))
 pack.definition.modules.forEach{m->val row=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL};row.addView(label(m.name+"\n"+m.id,13f),LinearLayout.LayoutParams(0,-2,1f));row.addView(Switch(this).apply{isChecked=m.enabled;setOnCheckedChangeListener{_,v->PackStore.setModuleEnabled(this@PackManagerActivity,pack.definition.id,m.id,v)}});box.addView(row)}
 box.addView(btn("Remove pack"){AlertDialog.Builder(this).setMessage("Remove "+pack.definition.name+"?").setNegativeButton("Cancel",null).setPositiveButton("Remove"){_,_->PackStore.remove(this,pack.definition.id);refresh()}.show()});root.addView(box)}
 root.addView(label("Module logs",19f));root.addView(btn("View recent logs"){AlertDialog.Builder(this).setTitle("Module logs").setMessage(ModuleLog.read(this).joinToString("\n").ifBlank{"No logs"}).setPositiveButton("Close",null).show()})}
 @Deprecated("Deprecated") override fun onActivityResult(r:Int,c:Int,d:Intent?){super.onActivityResult(r,c,d);if(r==pick&&c==RESULT_OK){val u=d?.data?:return;try{contentResolver.takePersistableUriPermission(u,Intent.FLAG_GRANT_READ_URI_PERMISSION)}catch(_:Exception){};when(val x=PackStore.install(this,u)){is PackParseResult.Success->msg.text="Installed "+x.pack.name+" ("+x.pack.modules.size+" modules)";is PackParseResult.Failure->msg.text="Import failed: "+x.reason+" "+x.details.joinToString()};refresh()}}
}
