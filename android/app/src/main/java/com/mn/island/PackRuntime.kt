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
 enum class State { COLLAPSED, COMPACT, EXPANDED }
 @Volatile private var state=State.COLLAPSED
 @Volatile private var visible=false
 @Volatile private var title=""
 @Volatile private var body=""
 @Volatile private var kind="notification"
 @Volatile private var values=JSONObject()
 @Volatile private var definition=JSONObject()
 @Volatile private var autoExpand=true
 @Volatile private var autoCollapse=true
 @Volatile private var expandMs=2000L
 @Volatile private var collapseMs=5000L
 private val handler=android.os.Handler(android.os.Looper.getMainLooper())
 private var expandTask:Runnable?=null
 private var collapseTask:Runnable?=null
 private var token=0
 @Volatile private var context:Context?=null
 private val animator by lazy{android.animation.ValueAnimator.ofFloat(0f,1f).apply{duration=200;addUpdateListener{redraw(it.animatedValue as Float)}}}
 fun updateSettings(c:Context,e:Boolean,k:Boolean,es:Int,cs:Int){context=c.applicationContext;autoExpand=e;autoCollapse=k;expandMs=es.coerceIn(1,10)*1000L;collapseMs=cs.coerceIn(1,10)*1000L;if(!e){expandTask?.let(handler::removeCallbacks);expandTask=null};if(!k){collapseTask?.let(handler::removeCallbacks);collapseTask=null}}
 fun setExpanded(v:Boolean)=setState(if(v)State.EXPANDED else State.COLLAPSED)
 fun setState(s:State){if(state==s)return;state=s;animate();if(s!=State.COLLAPSED&&autoCollapse)scheduleCollapse()}
 fun dismiss(){visible=false;token++;cancel();animate()}
 private fun cancel(){expandTask?.let(handler::removeCallbacks);collapseTask?.let(handler::removeCallbacks);expandTask=null;collapseTask=null}
 private fun animate(){try{animator.cancel();animator.start()}catch(_:Exception){redraw(1f)}}
 private fun scheduleCollapse(){collapseTask?.let(handler::removeCallbacks);val id=token;val task=Runnable{if(visible&&id==token)setState(State.COLLAPSED)};collapseTask=task;handler.postDelayed(task,collapseMs)}
 fun show(c:Context,m:ModuleDefinition,v:JSONObject){context=c.applicationContext;val p=c.getSharedPreferences("island_settings",Context.MODE_PRIVATE);autoExpand=p.getBoolean("auto_expand",true);autoCollapse=p.getBoolean("auto_collapse",true);expandMs=p.getInt("expand_delay",2).coerceIn(1,10)*1000L;collapseMs=p.getInt("collapse_delay",5).coerceIn(1,10)*1000L;token++;cancel();values=JSONObject(v.toString());definition=JSONObject(m.display.toString());kind=definition.optString("type","notification");val cpt=definition.optJSONObject("components");fun get(k:String):String{val raw=cpt?.optString(k,"").orEmpty();val mt=Regex("\\{\\{([^}]+)}}").find(raw)?:return raw;return values.opt(mt.groupValues[1])?.toString().orEmpty()};title=get("title").ifBlank{m.name};body=get("message").ifBlank{get("subtitle")};visible=true;state=State.COMPACT;animate();if(autoExpand){val id=token;val t=Runnable{if(visible&&id==token)setState(State.EXPANDED)};expandTask=t;handler.postDelayed(t,expandMs)};if(autoCollapse)scheduleCollapse()}
 private fun valOf(k:String):String=values.opt(k)?.toString().orEmpty()
 private fun drawText(c:android.graphics.Canvas,p:android.graphics.Paint,s:String,x:Float,y:Float,max:Float){if(s.isBlank())return;var t=s;while(t.isNotEmpty()&&p.measureText(t)>max)t=t.dropLast(1);c.drawText(t,x,y,p)}
 private fun components(c:android.graphics.Canvas,p:android.graphics.Paint,a:org.json.JSONArray,d:Float,w:Float){var y=0f;for(i in 0 until a.length()){val o=a.optJSONObject(i)?:continue;val t=o.optString("type","text");val raw=o.optString("value",o.optString("text",""));val mt=Regex("\\{\\{([^}]+)}}").find(raw);val s=if(mt==null)raw else values.opt(mt.groupValues[1])?.toString().orEmpty();p.color=android.graphics.Color.WHITE;p.textSize=o.optDouble("size",12.0).toFloat()*d;when(t){"text","title","label"->{drawText(c,p,s,14*d,48*d+y,w-28*d);y+=p.textSize+5*d};"divider"->{p.color=0x55ffffff;c.drawLine(14*d,48*d+y,w-14*d,48*d+y,p);y+=8*d};"spacer"->y+=o.optDouble("height",8.0).toFloat()*d;"progress","progress_bar"->{val n=values.optDouble(o.optString("field","progress"),o.optDouble("value",0.0)).coerceIn(0.0,100.0);p.color=0xff454955.toInt();c.drawRoundRect(14*d,48*d+y,w-14*d,54*d+y,3*d,3*d,p);p.color=0xff91a9ff.toInt();c.drawRoundRect(14*d,48*d+y,(14+(w/d-28)*n/100).toFloat()*d,54*d+y,3*d,3*d,p);y+=16*d};"waveform"->{p.color=0xffff5555.toInt();for(j in 0..23){val x=14*d+j*4*d;val h=(4+j*7%12)*d;c.drawRoundRect(x,48*d+y-h/2,x+2*d,48*d+y+h/2,d,d,p)};y+=20*d};"image","icon"->{p.color=0xff788bc8.toInt();c.drawCircle(24*d,54*d+y,9*d,p);y+=22*d};"button"->{p.color=0xff394b82.toInt();c.drawRoundRect(14*d,36*d+y,w-14*d,58*d+y,8*d,8*d,p);p.color=android.graphics.Color.WHITE;drawText(c,p,s,22*d,51*d+y,w-44*d);y+=27*d};"group","row","column"->{val children=o.optJSONArray("children");if(children!=null)components(c,p,children,d,w)}}}}
 private fun redraw(scale:Float=1f){val c=context?:return;if(!visible){Island.size(1,1);Island.draw{};return};val d=c.resources.displayMetrics.density;val w=when(state){State.COLLAPSED->164;State.COMPACT->250;State.EXPANDED->300};val custom=definition.optJSONObject("states")?.optJSONObject("expanded");val h=when(state){State.COLLAPSED->32;State.COMPACT->46;State.EXPANDED->if(kind=="custom")custom?.optInt("height",112)?:112 else when(kind){"notification"->104;"media"->116;"progress"->94;"live_activity"->108;"status"->86;else->96}};Island.size((w*d).toInt(),(h*d).toInt());Island.draw{canvas->if(!visible)return@draw;val p=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);val ww=canvas.width.toFloat();p.color=android.graphics.Color.BLACK;canvas.drawRoundRect(0f,0f,ww,canvas.height.toFloat(),22*d,22*d,p);p.color=0x22ffffff;p.style=android.graphics.Paint.Style.STROKE;p.strokeWidth=d;canvas.drawRoundRect(.5f,.5f,ww-.5f,canvas.height-.5f,22*d,22*d,p);p.style=android.graphics.Paint.Style.FILL;p.color=android.graphics.Color.WHITE;p.textSize=(if(state==State.COLLAPSED)10 else 12)*d;p.typeface=android.graphics.Typeface.DEFAULT_BOLD;drawText(canvas,p,title,14*d,21*d,ww-28*d);if(state!=State.COLLAPSED){p.typeface=android.graphics.Typeface.DEFAULT;p.textSize=10*d;p.color=0xffc8cad2.toInt();when(kind){"media"->{drawText(canvas,p,valOf("artist").ifBlank{body},14*d,40*d,ww-28*d);p.color=0xff8da6ff.toInt();canvas.drawCircle(ww-25*d,25*d,9*d,p);p.color=android.graphics.Color.WHITE;drawText(canvas,p,"▶",ww-29*d,29*d,12*d);if(state==State.EXPANDED)drawText(canvas,p,"Previous       Play / Pause       Next",14*d,78*d,ww-28*d)};"progress"->{drawText(canvas,p,body,14*d,40*d,ww-28*d);val n=values.optDouble("progress",values.optDouble("percent",0.0)).coerceIn(0.0,100.0);p.color=0xff454955.toInt();canvas.drawRoundRect(14*d,51*d,ww-14*d,57*d,3*d,3*d,p);p.color=0xff8da6ff.toInt();canvas.drawRoundRect(14*d,51*d,(14+(w-28)*n/100).toFloat()*d,57*d,3*d,3*d,p);if(state==State.EXPANDED)drawText(canvas,p,n.toInt().toString()+"%",14*d,77*d,ww-28*d)};"live_activity"->{drawText(canvas,p,body,14*d,40*d,ww-28*d);if(state==State.EXPANDED){drawText(canvas,p,valOf("detail"),14*d,62*d,ww-28*d);drawText(canvas,p,valOf("status"),14*d,83*d,ww-28*d)}};"status"->{drawText(canvas,p,body.ifBlank{valOf("state")},14*d,40*d,ww-28*d);if(state==State.EXPANDED)drawText(canvas,p,valOf("detail"),14*d,62*d,ww-28*d)};"custom"->{val sn=if(state==State.EXPANDED)"expanded" else "compact";val a=definition.optJSONObject("states")?.optJSONObject(sn)?.optJSONArray("components");if(a!=null)components(canvas,p,a,d,ww)else drawText(canvas,p,body,14*d,42*d,ww-28*d)};else->{drawText(canvas,p,body,14*d,42*d,ww-28*d);if(state==State.EXPANDED){drawText(canvas,p,valOf("timestamp"),14*d,64*d,ww-28*d);drawText(canvas,p,valOf("package"),14*d,84*d,ww-28*d)}}}}}}
}
