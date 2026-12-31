package com.mn.island

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.provider.Settings
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

data class InstalledPack(val file: File, val definition: PackDefinition)

object PackStore {
    private const val PREFS = "pack_module_states"
    private fun root(c:Context)=File(c.filesDir,"packs").apply{mkdirs()}
    @Synchronized fun install(c:Context,uri:Uri):PackParseResult {
        val parsed=PackParser.parse(c,uri)
        if(parsed !is PackParseResult.Success)return parsed
        val dest=File(root(c),"${safe(parsed.pack.id)}.zip")
        val tmp=File(root(c),"${safe(parsed.pack.id)}.tmp")
        return try {
            c.contentResolver.openInputStream(uri)?.use{input->FileOutputStream(tmp).use{out->
                val buf=ByteArray(8192);var total=0L
                while(true){val n=input.read(buf);if(n<0)break;total+=n
                    if(total>30L*1024*1024)throw IllegalArgumentException("Pack exceeds 30 MB")
                    out.write(buf,0,n)}
            }}?:return PackParseResult.Failure("Cannot read selected pack.")
            if(!tmp.renameTo(dest)){tmp.copyTo(dest,true);tmp.delete()}
            parsed
        }catch(e:Exception){tmp.delete();PackParseResult.Failure("Pack install failed: ${e.message}")}
    }
    @Synchronized fun list(c:Context):List<InstalledPack> =
        root(c).listFiles{f->f.isFile&&f.extension.equals("zip",true)}.orEmpty().mapNotNull{file->
            val parsed=PackParser.parse(file) as? PackParseResult.Success?:return@mapNotNull null
            val prefs=c.getSharedPreferences(PREFS,Context.MODE_PRIVATE)
            val modules=parsed.pack.modules.map{it.copy(enabled=prefs.getBoolean(key(parsed.pack.id,it.id),it.enabled))}
            InstalledPack(file,parsed.pack.copy(modules=modules))
        }
    fun setModuleEnabled(c:Context,p:String,m:String,e:Boolean){c.getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit().putBoolean(key(p,m),e).apply();PackRuntime.invalidate()}
    @Synchronized fun remove(c:Context,p:String):Boolean{val ok=File(root(c),"${safe(p)}.zip").delete();PackRuntime.invalidate();return ok}
    private fun key(p:String,m:String)="module:$p:$m"
    private fun safe(v:String)=v.replace(Regex("[^A-Za-z0-9._-]"),"_").take(100)
}

object ModuleLog {
    private const val PREFS="module_runtime_logs";private const val KEY="entries"
    @Synchronized fun write(c:Context,msg:String){Log.i("IslandModules",msg);val p=c.getSharedPreferences(PREFS,Context.MODE_PRIVATE)
        val old=p.getString(KEY,"").orEmpty().lines().filter{it.isNotBlank()}
        p.edit().putString(KEY,(old+"${System.currentTimeMillis()}: $msg").takeLast(200).joinToString("\n")).apply()}
    fun read(c:Context):List<String> = c.getSharedPreferences(PREFS,Context.MODE_PRIVATE).getString(KEY,"").orEmpty().lines().filter{it.isNotBlank()}.takeLast(200).reversed()
}

object PackRuntime {
    @Volatile private var cached:List<InstalledPack> = emptyList()
    @Volatile private var loadedAt=0L
    @Synchronized fun invalidate(){cached=emptyList();loadedAt=0}
    private fun packs(c:Context):List<InstalledPack>{if(cached.isEmpty()||System.currentTimeMillis()-loadedAt>5000){cached=PackStore.list(c);loadedAt=System.currentTimeMillis()};return cached}
    fun dispatch(c:Context,event:String,values:JSONObject){
        for(pack in packs(c))for(module in pack.definition.modules){if(!module.enabled)continue
            for(i in 0 until module.triggers.length()){val trigger=module.triggers.optJSONObject(i)?:continue
                if(trigger.optString("event")!=event||!FilterEngine.matches(trigger.opt("filter"),values))continue
                ModuleLog.write(c,"TRIGGER pack=${pack.definition.id} module=${module.id} event=$event")
                val action=trigger.optString("action").takeIf{it.isNotBlank()}
                if(action!=null)ActionExecutor.execute(c,pack.definition.id,module,action)
                if(module.display.optString("type").isNotBlank())IslandDisplay.show(c,module,values)
            }
        }
    }
    fun runAction(c:Context,p:String,m:String,a:String):Boolean{
        val module=packs(c).firstOrNull{it.definition.id==p}?.definition?.modules?.firstOrNull{it.id==m}?:return false
        return ActionExecutor.execute(c,p,module,a)
    }
}

object FilterEngine {
    fun matches(value:Any?,data:JSONObject):Boolean{
        if(value==null||value==JSONObject.NULL)return true
        if(value !is JSONObject)return false
        val keys=value.keys()
        while(keys.hasNext()){val key=keys.next();val expected=value.opt(key);val actual=data.opt(key)
            if(expected is JSONObject){val op=expected.optString("op","eq");val target=expected.opt("value")
                val a=actual?.toString()?.toDoubleOrNull();val b=target?.toString()?.toDoubleOrNull()
                val ok=when(op){
                    "eq"->actual?.toString()==target?.toString();"neq"->actual?.toString()!=target?.toString()
                    "gt"->a!=null&&b!=null&&a>b;"gte"->a!=null&&b!=null&&a>=b
                    "lt"->a!=null&&b!=null&&a<b;"lte"->a!=null&&b!=null&&a<=b
                    "contains"->actual?.toString()?.contains(target?.toString().orEmpty(),true)==true
                    "exists"->if(target==false)actual==null else actual!=null
                    "in"->(target as? JSONArray)?.let{arr->(0 until arr.length()).any{arr.opt(it).toString()==actual?.toString()}}==true
                    else->false}
                if(!ok)return false
            }else if(actual?.toString()!=expected?.toString())return false
        };return true
    }
}

object ActionExecutor {
    fun execute(c:Context,pack:String,module:ModuleDefinition,id:String):Boolean{
        val action=module.actions.optJSONObject(id)?:return fail(c,pack,module,id,0,"Action not found")
        val ops=action.optJSONArray("operations")?:return fail(c,pack,module,id,0,"Missing operations array")
        if(ops.length()==0)return fail(c,pack,module,id,0,"Operations array is empty")
        for(i in 0 until ops.length()){val op=ops.optJSONObject(i)?:return fail(c,pack,module,id,i+1,"Operation must be an object")
            val error=try{perform(c,op)}catch(e:Exception){e.message?:e.javaClass.simpleName}
            if(error!=null)return fail(c,pack,module,id,i+1,error)
            ModuleLog.write(c,"OK pack=$pack module=${module.id} action=$id operation=${i+1}")
        };return true
    }
    private fun fail(c:Context,p:String,m:ModuleDefinition,a:String,n:Int,reason:String):Boolean{ModuleLog.write(c,"FAIL pack=$p module=${m.id} action=$a operation=$n reason=$reason");return false}
    private fun open(c:Context,i:Intent):String?{i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);if(i.resolveActivity(c.packageManager)==null)return "No application can handle operation";c.startActivity(i);return null}
    private fun perform(c:Context,o:JSONObject):String?=when(val type=o.optString("type")){
        "application.open"->{val p=o.optString("package");if(p.isBlank())"Missing package" else{val i=c.packageManager.getLaunchIntentForPackage(p)?:return "App not installed or launchable: $p";i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);c.startActivity(i);null}}
        "url.open"->{val u=o.optString("url");if(!u.startsWith("https://")&&!u.startsWith("http://"))"Only HTTP(S) URLs are allowed" else open(c,Intent(Intent.ACTION_VIEW,Uri.parse(u)))}
        "settings.open"->open(c,Intent(Settings.ACTION_SETTINGS))
        "settings.wifi"->open(c,Intent(Settings.ACTION_WIFI_SETTINGS))
        "settings.bluetooth"->open(c,Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
        "settings.notification_access"->open(c,Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        "notification.open"->{val p=o.optString("package");open(c,Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra("android.provider.extra.APP_PACKAGE",p))}
        "island.expand"->{IslandDisplay.setExpanded(true);null}
        "island.collapse"->{IslandDisplay.setExpanded(false);null}
        "island.dismiss"->{IslandDisplay.dismiss();null}
        "media.play","media.pause","media.next","media.previous","media.toggle"->{
            val key=when(type){"media.play"->android.view.KeyEvent.KEYCODE_MEDIA_PLAY;"media.pause"->android.view.KeyEvent.KEYCODE_MEDIA_PAUSE;"media.next"->android.view.KeyEvent.KEYCODE_MEDIA_NEXT;"media.previous"->android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS;else->android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE}
            val am=c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            @Suppress("DEPRECATION")
            am.dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN,key))
            @Suppress("DEPRECATION")
            am.dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP,key));null}
        "timer.start","timer.pause","timer.resume","timer.reset","timer.stop",
        "stopwatch.start","stopwatch.pause","stopwatch.resume","stopwatch.reset","stopwatch.stop"->IslandTimers.perform(c,type)
        else->"Unsupported operation type: $type"
    }
}

object IslandTimers {
    private const val PREF="island_pack_timers"
    fun perform(c:Context,type:String):String?{val p=c.getSharedPreferences(PREF,Context.MODE_PRIVATE);val k=if(type.startsWith("stopwatch"))"stopwatch" else "timer"
        val now=System.currentTimeMillis();val running=p.getBoolean("${k}_running",false);val elapsed=p.getLong("${k}_elapsed",0);val start=p.getLong("${k}_start",0)
        when(type.substringAfter('.')){
            "start"->{p.edit().putBoolean("${k}_running",true).putLong("${k}_start",now).apply()}
            "pause"->{if(!running)return "No active $k";p.edit().putBoolean("${k}_running",false).putLong("${k}_elapsed",elapsed+now-start).apply()}
            "resume"->{if(running)return "$k already running";p.edit().putBoolean("${k}_running",true).putLong("${k}_start",now).apply()}
            "reset","stop"->p.edit().putBoolean("${k}_running",false).putLong("${k}_elapsed",0).putLong("${k}_start",0).apply()
        };ModuleLog.write(c,"TIMER $k operation=$type");return null}
}

object IslandDisplay {
    @Volatile private var expanded=false;@Volatile private var visible=false
    @Volatile private var title="";@Volatile private var body=""
    fun setExpanded(v:Boolean){expanded=v}
    fun dismiss(){visible=false}
    fun show(c:Context,m:ModuleDefinition,data:JSONObject){val d=m.display;val comps=d.optJSONObject("components")
        fun resolve(k:String):String{val raw=comps?.optString(k,"").orEmpty();val key=Regex("\\{\\{([^}]+)}}").find(raw)?.groupValues?.getOrNull(1);return if(key==null)raw else data.opt(key)?.toString().orEmpty()}
        title=resolve("title").ifBlank{m.name};body=resolve("message").ifBlank{resolve("subtitle")};visible=true
        val h=if(expanded)76 else 42;Island.size(if(expanded)300 else 250,h)
        Island.draw{canvas->if(!visible)return@draw
            val density=c.resources.displayMetrics.density;val p=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            p.color=android.graphics.Color.BLACK;canvas.drawRoundRect(0f,0f,canvas.width.toFloat(),canvas.height.toFloat(),20f*density,20f*density,p)
            p.color=android.graphics.Color.WHITE;p.textSize=12f*density;p.typeface=android.graphics.Typeface.DEFAULT_BOLD
            canvas.drawText(title.take(34),14f*density,24f*density,p)
            if(expanded&&body.isNotBlank()){p.textSize=10f*density;p.typeface=android.graphics.Typeface.DEFAULT;canvas.drawText(body.take(60),14f*density,48f*density,p)}
        }
    }
}
