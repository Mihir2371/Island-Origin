package com.mn.island

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

data class InstalledPack(val file: File, val definition: PackDefinition)

object PackStore {
    private const val PREFS = "pack_module_states"
    private fun root(context: Context) = File(context.filesDir, "packs").apply { mkdirs() }

    @Synchronized
    fun install(context: Context, source: Uri): PackParseResult {
        val parsed = PackParser.parse(context, source)
        if (parsed !is PackParseResult.Success) return parsed
        val destination = File(root(context), "${safe(parsed.pack.id)}.zip")
        val temp = File(root(context), "${safe(parsed.pack.id)}.tmp")
        return try {
            context.contentResolver.openInputStream(source)?.use { input ->
                FileOutputStream(temp).use { output -> input.copyTo(output) }
            } ?: return PackParseResult.Failure("Cannot read selected pack.")
            if (!temp.renameTo(destination)) {
                temp.copyTo(destination, overwrite = true)
                temp.delete()
            }
            parsed
        } catch (e: Exception) {
            temp.delete()
            PackParseResult.Failure("Pack install failed: ${e.message ?: "storage error"}")
        }
    }

    @Synchronized
    fun list(context: Context): List<InstalledPack> {
        return root(context).listFiles { f -> f.isFile && f.extension.equals("zip", true) }
            .orEmpty().mapNotNull { file ->
                val parsed = PackParser.parse(file)
                if (parsed !is PackParseResult.Success) return@mapNotNull null
                val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                val modules = parsed.pack.modules.map { module ->
                    module.copy(enabled = prefs.getBoolean(key(parsed.pack.id, module.id), module.enabled))
                }
                InstalledPack(file, parsed.pack.copy(modules = modules))
            }
    }

    fun setModuleEnabled(context: Context, packId: String, moduleId: String, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(key(packId, moduleId), enabled).apply()
    }

    @Synchronized
    fun remove(context: Context, packId: String): Boolean =
        File(root(context), "${safe(packId)}.zip").delete()

    private fun key(pack: String, module: String) = "module:$pack:$module"
    private fun safe(value: String) = value.replace(Regex("[^A-Za-z0-9._-]"), "_").take(100)
}

object ModuleLog {
    private const val PREFS = "module_runtime_logs"
    private const val KEY = "entries"
    @Synchronized
    fun write(context: Context, message: String) {
        Log.i("IslandModules", message)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val old = prefs.getString(KEY, "").orEmpty().lines().filter { it.isNotBlank() }
        prefs.edit().putString(KEY, (old + "${System.currentTimeMillis()}: $message").takeLast(150).joinToString("\n")).apply()
    }
    fun read(context: Context): List<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "").orEmpty()
            .lines().filter { it.isNotBlank() }.takeLast(150).reversed()
}

object PackRuntime {
    fun dispatch(context: Context, event: String, values: JSONObject) {
        val packs = PackStore.list(context)
        for (installed in packs) {
            for (module in installed.definition.modules) {
                if (!module.enabled) continue
                val triggers = module.triggers
                for (i in 0 until triggers.length()) {
                    val trigger = triggers.optJSONObject(i) ?: continue
                    if (trigger.optString("event") != event) continue
                    if (!matches(trigger.optJSONObject("filter"), values)) continue
                    ModuleLog.write(context, "TRIGGER pack=${installed.definition.id} module=${module.id} event=$event")
                    val actionId = trigger.optString("action").takeIf { it.isNotBlank() } ?: continue
                    ActionExecutor.execute(context, installed.definition.id, module, actionId)
                }
            }
        }
    }

    private fun matches(filter: JSONObject?, values: JSONObject): Boolean {
        if (filter == null) return true
        val keys = filter.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (values.opt(key)?.toString() != filter.opt(key)?.toString()) return false
        }
        return true
    }
}

object ActionExecutor {
    fun execute(context: Context, packId: String, module: ModuleDefinition, actionId: String): Boolean {
        val action = module.actions.optJSONObject(actionId)
        if (action == null) {
            ModuleLog.write(context, "FAIL module=${module.id} action=$actionId operation=0 reason=Action not found")
            return false
        }
        val operations = action.optJSONArray("operations")
        if (operations == null || operations.length() == 0) {
            ModuleLog.write(context, "FAIL module=${module.id} action=$actionId operation=0 reason=Operations array is missing or empty")
            return false
        }
        for (index in 0 until operations.length()) {
            val operation = operations.optJSONObject(index)
            val result = try {
                if (operation == null) "Operation must be a JSON object"
                else runOperation(context, operation)
            } catch (e: Exception) {
                e.message ?: e.javaClass.simpleName
            }
            if (result != null) {
                ModuleLog.write(context, "FAIL pack=$packId module=${module.id} action=$actionId operation=${index + 1} reason=$result")
                return false
            }
            ModuleLog.write(context, "OK module=${module.id} action=$actionId operation=${index + 1}")
        }
        return true
    }

    /** Returns null on success, otherwise a user-readable failure reason. */
    private fun runOperation(context: Context, op: JSONObject): String? {
        return when (op.optString("type")) {
            "application.open" -> {
                val packageName = op.optString("package")
                if (packageName.isBlank()) return "Missing package parameter"
                val launch = context.packageManager.getLaunchIntentForPackage(packageName)
                    ?: return "Application is not installed or has no launch activity: $packageName"
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launch)
                null
            }
            "url.open" -> {
                val url = op.optString("url")
                if (!(url.startsWith("https://") || url.startsWith("http://"))) return "Only HTTP and HTTPS URLs are allowed"
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (intent.resolveActivity(context.packageManager) == null) return "No app can open this URL"
                context.startActivity(intent)
                null
            }
            else -> "Unsupported operation type: ${op.optString("type", "(missing)")}"
        }
    }
}
