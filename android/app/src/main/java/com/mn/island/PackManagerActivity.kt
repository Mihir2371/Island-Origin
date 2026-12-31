package com.mn.island

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
class PackManagerActivity : ComponentActivity() {
    private var packs by mutableStateOf<List<InstalledPack>>(emptyList())
    private var logs by mutableStateOf<List<String>>(emptyList())
    private var message by mutableStateOf("")
    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val result = PackStore.install(this, uri)
            message = when (result) {
                is PackParseResult.Success -> "Installed ${result.pack.name} (${result.pack.modules.size} valid modules)."
                is PackParseResult.Failure -> "Import failed: ${result.reason} ${result.details.joinToString()}"
            }
            refresh()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        refresh()
        setContent {
            MaterialTheme {
                Scaffold(topBar = { TopAppBar(title = { Text("Module packs") }) }) { padding ->
                    Column(Modifier.fillMaxSize().padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = { picker.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) }, modifier = Modifier.fillMaxWidth()) {
                            Text("Import pack (.zip)")
                        }
                        OutlinedButton(onClick = { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }, modifier = Modifier.fillMaxWidth()) {
                            Text("Grant notification access")
                        }
                        if (message.isNotBlank()) Text(message, style = MaterialTheme.typography.bodySmall)
                        Text("Installed packs", style = MaterialTheme.typography.titleLarge)
                        if (packs.isEmpty()) Text("No packs installed yet.")
                        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(packs, key = { it.definition.id }) { installed ->
                                ElevatedCard(Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(installed.definition.name, style = MaterialTheme.typography.titleMedium)
                                        Text("v${installed.definition.version} · ${installed.definition.id}", style = MaterialTheme.typography.bodySmall)
                                        Text(installed.definition.description.orEmpty(), style = MaterialTheme.typography.bodySmall)
                                        installed.definition.modules.forEach { module ->
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                Column(Modifier.weight(1f)) {
                                                    Text(module.name)
                                                    Text(module.id, style = MaterialTheme.typography.labelSmall)
                                                }
                                                Switch(
                                                    checked = module.enabled,
                                                    onCheckedChange = {
                                                        PackStore.setModuleEnabled(this@PackManagerActivity, installed.definition.id, module.id, it)
                                                        refresh()
                                                    }
                                                )
                                            }
                                        }
                                        TextButton(onClick = {
                                            PackStore.remove(this@PackManagerActivity, installed.definition.id)
                                            message = "Pack removed."
                                            refresh()
                                        }) { Text("Remove pack") }
                                    }
                                }
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Module logs", style = MaterialTheme.typography.titleMedium)
                            TextButton(onClick = { logs = ModuleLog.read(this@PackManagerActivity) }) { Text("Refresh") }
                        }
                        LazyColumn(Modifier.heightIn(max = 180.dp)) {
                            items(logs) { Text(it, style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        packs = PackStore.list(this)
        logs = ModuleLog.read(this)
    }
}
