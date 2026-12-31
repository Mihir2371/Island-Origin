package com.mn.island

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.ZipFile

/**
 * Reads and validates the first-level structure of an Island module pack.
 *
 * Parsing is deliberately separate from runtime execution: this class never
 * registers triggers, renders displays, or executes actions.
 */
object PackParser {
    private const val INDEX_PATH = "index.json"
    private const val MAX_ARCHIVE_BYTES = 30L * 1024L * 1024L
    private const val MAX_UNCOMPRESSED_BYTES = 40L * 1024L * 1024L
    private const val MAX_INDEX_BYTES = 256L * 1024L
    private const val MAX_MODULE_BYTES = 1024L * 1024L
    private const val MAX_ENTRIES = 512
    private const val MAX_MODULES = 128

    /**
     * Parse a ZIP selected through Android's Storage Access Framework.
     * The temporary archive is stored in cache and deleted after parsing.
     */
    @Throws(IOException::class)
    fun parse(context: Context, uri: Uri): PackParseResult {
        val temp = File.createTempFile("island-pack-", ".zip", context.cacheDir)
        try {
            val input = context.contentResolver.openInputStream(uri)
                ?: return failure("Unable to open the selected pack.")
            input.use { source ->
                FileOutputStream(temp).use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var total = 0L
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > MAX_ARCHIVE_BYTES) {
                            return failure("Pack archive exceeds the 30 MB import limit.")
                        }
                        output.write(buffer, 0, count)
                    }
                }
            }
            return parse(temp)
        } finally {
            temp.delete()
        }
    }

    /** Parse a ZIP file already available to the app. */
    fun parse(archive: File): PackParseResult {
        if (!archive.isFile) return failure("Pack archive does not exist.")
        if (archive.length() > MAX_ARCHIVE_BYTES) {
            return failure("Pack archive exceeds the 30 MB import limit.")
        }

        return try {
            ZipFile(archive).use { zip ->
                val entries = LinkedHashMap<String, java.util.zip.ZipEntry>()
                var totalUncompressed = 0L
                val enumeration = zip.entries()
                while (enumeration.hasMoreElements()) {
                    val entry = enumeration.nextElement()
                    val name = entry.name
                    if (!isSafePackPath(name)) {
                        return failure("Unsafe ZIP entry path: $name")
                    }
                    if (entries.containsKey(name)) {
                        return failure("Duplicate ZIP entry: $name")
                    }
                    if (entries.size >= MAX_ENTRIES) {
                        return failure("Pack contains more than $MAX_ENTRIES entries.")
                    }
                    if (!entry.isDirectory) {
                        if (entry.size > 0) totalUncompressed += entry.size
                        if (totalUncompressed > MAX_UNCOMPRESSED_BYTES) {
                            return failure("Pack expands beyond the 40 MB unpacked limit.")
                        }
                    }
                    entries[name] = entry
                }

                val indexEntry = entries[INDEX_PATH]
                    ?: return failure("Missing required root file: $INDEX_PATH")
                if (indexEntry.isDirectory) return failure("$INDEX_PATH must be a file.")
                if (indexEntry.size > MAX_INDEX_BYTES) {
                    return failure("$INDEX_PATH exceeds the 256 KB limit.")
                }

                val indexText = zip.getInputStream(indexEntry).bufferedReader(Charsets.UTF_8).use { it.readText() }
                val index = parseObject(indexText, INDEX_PATH)
                    ?: return failure("Invalid JSON in $INDEX_PATH.")

                val schemaVersion = index.optInt("schemaVersion", -1)
                if (schemaVersion != 1) {
                    return failure("Unsupported schemaVersion: $schemaVersion. This parser supports version 1.")
                }

                val packObject = index.optJSONObject("pack")
                    ?: return failure("$INDEX_PATH: 'pack' must be a JSON object.")
                val packId = requiredString(packObject, "id", "$INDEX_PATH pack")
                    ?: return failure("$INDEX_PATH: pack.id is required.")
                val packName = requiredString(packObject, "name", "$INDEX_PATH pack")
                    ?: return failure("$INDEX_PATH: pack.name is required.")
                val packVersion = requiredString(packObject, "version", "$INDEX_PATH pack")
                    ?: return failure("$INDEX_PATH: pack.version is required.")
                val author = packObject.optString("author").takeIf { it.isNotBlank() }
                val description = packObject.optString("description").takeIf { it.isNotBlank() }
                val iconPath = packObject.optString("icon").takeIf { it.isNotBlank() }
                if (iconPath != null && !isSafePackPath(iconPath)) {
                    return failure("$INDEX_PATH: pack.icon contains an unsafe path.")
                }

                val moduleEntries = index.optJSONArray("modules")
                    ?: return failure("$INDEX_PATH: 'modules' must be a JSON array.")
                if (moduleEntries.length() == 0) return failure("$INDEX_PATH: at least one module is required.")
                if (moduleEntries.length() > MAX_MODULES) {
                    return failure("Pack contains more than $MAX_MODULES modules.")
                }

                val moduleIds = HashSet<String>()
                val modulePaths = HashSet<String>()
                val modules = ArrayList<ModuleDefinition>(moduleEntries.length())
                val errors = ArrayList<String>()

                for (i in 0 until moduleEntries.length()) {
                    val descriptor = moduleEntries.optJSONObject(i)
                    if (descriptor == null) {
                        errors += "modules[$i]: expected an object; skipped."
                        continue
                    }
                    val manifestId = requiredString(descriptor, "id", "modules[$i]")
                    val path = requiredString(descriptor, "file", "modules[$i]")
                    if (manifestId == null || path == null) {
                        errors += "modules[$i]: id and file are required; skipped."
                        continue
                    }
                    if (!isSafePackPath(path) || !path.startsWith("modules/") || !path.endsWith(".json")) {
                        errors += "modules[$i]: invalid module path '$path'; skipped."
                        continue
                    }
                    if (!moduleIds.add(manifestId)) {
                        errors += "modules[$i]: duplicate module id '$manifestId'; skipped."
                        continue
                    }
                    if (!modulePaths.add(path)) {
                        errors += "modules[$i]: duplicate module file '$path'; skipped."
                        continue
                    }
                    val moduleEntry = entries[path]
                    if (moduleEntry == null || moduleEntry.isDirectory) {
                        errors += "modules[$i]: file '$path' is missing; skipped."
                        continue
                    }
                    if (moduleEntry.size > MAX_MODULE_BYTES) {
                        errors += "modules[$i]: '$path' exceeds the 1 MB limit; skipped."
                        continue
                    }

                    val moduleText = zip.getInputStream(moduleEntry).bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val moduleJson = parseObject(moduleText, path)
                    if (moduleJson == null) {
                        errors += "$path: invalid JSON object; skipped."
                        continue
                    }
                    val actualId = requiredString(moduleJson, "id", path)
                    val name = requiredString(moduleJson, "name", path)
                    val moduleDescription = requiredString(moduleJson, "description", path)
                    if (actualId == null || name == null || moduleDescription == null) {
                        errors += "$path: id, name and description are required; skipped."
                        continue
                    }
                    if (actualId != manifestId) {
                        errors += "$path: module id '$actualId' does not match index id '$manifestId'; skipped."
                        continue
                    }
                    if (moduleJson.optJSONArray("triggers") == null) {
                        errors += "$path: 'triggers' must be an array; skipped."
                        continue
                    }
                    if (moduleJson.optJSONObject("display") == null) {
                        errors += "$path: 'display' must be an object; skipped."
                        continue
                    }
                    if (moduleJson.optJSONObject("actions") == null) {
                        errors += "$path: 'actions' must be an object; skipped."
                        continue
                    }

                    modules += ModuleDefinition(
                        id = actualId,
                        name = name,
                        description = moduleDescription,
                        enabled = descriptor.optBoolean("enabled", true),
                        file = path,
                        triggers = moduleJson.getJSONArray("triggers"),
                        display = moduleJson.getJSONObject("display"),
                        actions = moduleJson.getJSONObject("actions")
                    )
                }

                if (modules.isEmpty()) {
                    return PackParseResult.Failure(
                        "No valid modules were found in this pack.",
                        errors
                    )
                }

                val iconExists = iconPath != null &&
                    entries[iconPath]?.isDirectory == false
                val warnings = ArrayList(errors)
                if (iconPath != null && !iconExists) {
                    warnings += "Pack icon '$iconPath' is missing; use Island's built-in fallback icon."
                }

                PackParseResult.Success(
                    pack = PackDefinition(
                        id = packId,
                        name = packName,
                        version = packVersion,
                        author = author,
                        description = description,
                        iconPath = iconPath.takeIf { iconExists },
                        modules = modules,
                        assetPaths = entries.keys.filter {
                            it.startsWith("assets/") && entries[it]?.isDirectory == false
                        }
                    ),
                    warnings = warnings
                )
            }
        } catch (e: JSONException) {
            failure("Malformed pack JSON: ${e.message ?: "unknown JSON error"}")
        } catch (e: IOException) {
            failure("Unable to read pack archive: ${e.message ?: "I/O error"}")
        } catch (e: SecurityException) {
            failure("Pack could not be accessed: ${e.message ?: "permission denied"}")
        } catch (e: Exception) {
            failure("Pack parsing failed: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun parseObject(text: String, source: String): JSONObject? {
        return try {
            JSONObject(text)
        } catch (_: JSONException) {
            null
        }
    }

    private fun requiredString(json: JSONObject, key: String, source: String): String? {
        val value = json.opt(key)
        return (value as? String)?.takeIf { it.isNotBlank() }
    }

    private fun isSafePackPath(path: String): Boolean {
        if (path.isBlank() || path.startsWith("/") || path.startsWith("\\")) return false
        if (path.contains('\\')) return false
        // ZIPs commonly include explicit directory entries ending in one slash.
        val normalized = path.removeSuffix("/")
        if (normalized.isBlank()) return false
        val segments = normalized.split('/')
        return segments.none { it.isBlank() || it == "." || it == ".." }
    }

    private fun failure(message: String) = PackParseResult.Failure(message)
}

data class PackDefinition(
    val id: String,
    val name: String,
    val version: String,
    val author: String?,
    val description: String?,
    /** Null means the UI should show Island's built-in fallback icon. */
    val iconPath: String?,
    val modules: List<ModuleDefinition>,
    /** Paths only; image bytes are intentionally not retained in memory. */
    val assetPaths: List<String>
)

data class ModuleDefinition(
    val id: String,
    val name: String,
    val description: String,
    val enabled: Boolean,
    val file: String,
    /** Stage-one parser preserves these sections without interpreting their schemas. */
    val triggers: JSONArray,
    val display: JSONObject,
    val actions: JSONObject
)

sealed class PackParseResult {
    data class Success(val pack: PackDefinition, val warnings: List<String>) : PackParseResult()
    data class Failure(val reason: String, val details: List<String> = emptyList()) : PackParseResult()
}
