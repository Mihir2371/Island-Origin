package com.mn.island

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext

class MainActivity : ComponentActivity() {
    private var overlayAllowed by mutableStateOf(false)
    private var overlayEnabled by mutableStateOf(false)
    private var autoExpand by mutableStateOf(true)
    private var autoCollapse by mutableStateOf(true)
    private var expandDelay by mutableIntStateOf(2)
    private var collapseDelay by mutableIntStateOf(5)
    private var callAccess by mutableStateOf(false)
    private val callPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> callAccess = granted; if (granted && overlayEnabled) Island.start(this) }
    private val overlaySettings = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { refreshPermission() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        refreshPermission()
        callAccess = checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val prefs = getSharedPreferences("island_settings", MODE_PRIVATE)
        overlayEnabled = prefs.getBoolean("overlay_enabled", false)
        autoExpand = prefs.getBoolean("auto_expand", true)
        autoCollapse = prefs.getBoolean("auto_collapse", true)
        expandDelay = prefs.getInt("expand_delay", 2).coerceIn(1, 10)
        collapseDelay = prefs.getInt("collapse_delay", 5).coerceIn(1, 10)
        setContent {
            val scheme = if (isSystemInDarkTheme()) darkColorScheme(primary = Color(0xFF9CB0FF), secondary = Color(0xFFB8C4FF), surface = Color(0xFF11131A), surfaceContainer = Color(0xFF1B1E28))
                else lightColorScheme(primary = Color(0xFF4059B8), secondary = Color(0xFF5969A8), surface = Color(0xFFF8F8FC), surfaceContainer = Color(0xFFEDEFF8))
            MaterialTheme(colorScheme = scheme) {
                IslandHome(allowed = overlayAllowed, enabled = overlayEnabled, callAccess = callAccess,
                    onRequestCallAccess = { if (!callAccess) callPermission.launch(android.Manifest.permission.READ_PHONE_STATE) },
                    autoExpand = autoExpand, autoCollapse = autoCollapse,
                    expandDelay = expandDelay, collapseDelay = collapseDelay,
                    onAutoExpand = { autoExpand = it; prefs().edit().putBoolean("auto_expand", it).apply(); IslandDisplay.updateSettings(this, autoExpand, autoCollapse, expandDelay, collapseDelay) },
                    onAutoCollapse = { autoCollapse = it; prefs().edit().putBoolean("auto_collapse", it).apply(); IslandDisplay.updateSettings(this, autoExpand, autoCollapse, expandDelay, collapseDelay) },
                    onExpandDelay = { expandDelay = it.coerceIn(1, 10); prefs().edit().putInt("expand_delay", expandDelay).apply(); IslandDisplay.updateSettings(this, autoExpand, autoCollapse, expandDelay, collapseDelay) },
                    onCollapseDelay = { collapseDelay = it.coerceIn(1, 10); prefs().edit().putInt("collapse_delay", collapseDelay).apply(); IslandDisplay.updateSettings(this, autoExpand, autoCollapse, expandDelay, collapseDelay) },
                    onEnable = { requestOverlayPermission() }, onToggle = { enabled ->
                    overlayEnabled = enabled
                    getSharedPreferences("island_settings", MODE_PRIVATE).edit().putBoolean("overlay_enabled", enabled).apply()
                    if (enabled) startIsland() else Island.stop(this)
                    refreshPermission()
                })
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshPermission()
        if (overlayAllowed && overlayEnabled) startIsland()
    }

    private fun prefs() = getSharedPreferences("island_settings", MODE_PRIVATE)
    private fun refreshPermission() { overlayAllowed = Settings.canDrawOverlays(this) }

    private fun requestOverlayPermission() {
        if (!overlayAllowed) overlaySettings.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
    }

    private fun startIsland() {
        if (!Settings.canDrawOverlays(this)) { requestOverlayPermission(); return }
        Island.size(250, 42)
        Island.position(8)
        Island.drawIPhone13Notch(250, 42, 21f, android.graphics.Color.BLACK)
        Island.start(this)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IslandHome(
    allowed: Boolean, enabled: Boolean, callAccess: Boolean, onRequestCallAccess: () -> Unit,
    autoExpand: Boolean, autoCollapse: Boolean,
    expandDelay: Int, collapseDelay: Int,
    onAutoExpand: (Boolean) -> Unit, onAutoCollapse: (Boolean) -> Unit,
    onExpandDelay: (Int) -> Unit, onCollapseDelay: (Int) -> Unit,
    onEnable: () -> Unit, onToggle: (Boolean) -> Unit
) {
    val context = LocalContext.current
    Scaffold(topBar = {
        CenterAlignedTopAppBar(title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                IslandMark(Modifier.size(30.dp))
                Text("Island", fontWeight = FontWeight.Bold)
            }
        })
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 22.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Spacer(Modifier.height(5.dp))
            Text("Your screen, elevated.", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text("A clean floating island for your Android experience.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = { context.startActivity(Intent(context, PackManagerActivity::class.java)) }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.Extension, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Manage module packs")
            }
            Box(Modifier.fillMaxWidth().height(174.dp).clip(RoundedCornerShape(28.dp)).background(MaterialTheme.colorScheme.surfaceContainer), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(15.dp)) {
                    Box(Modifier.width(174.dp).height(42.dp).clip(RoundedCornerShape(24.dp)).background(Color.Black), contentAlignment = Alignment.Center) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            Box(Modifier.size(7.dp).clip(RoundedCornerShape(50)).background(Color(0xFF7C9AFF)))
                            Box(Modifier.width(25.dp).height(4.dp).clip(RoundedCornerShape(4.dp)).background(Color.DarkGray))
                        }
                    }
                    Text("IPHONE 13-STYLE NOTCH", style = MaterialTheme.typography.labelMedium, letterSpacing = 1.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            ElevatedCard(shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Layers, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Floating island", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(if (allowed && enabled) "Running on top of your apps" else "Show the pill overlay", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = allowed && enabled, onCheckedChange = {
                            if (!allowed) onEnable() else onToggle(it)
                        })
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (allowed) Icons.Rounded.CheckCircle else Icons.Rounded.Info, contentDescription = null, tint = if (allowed) Color(0xFF31966B) else MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(10.dp))
                        Text(if (allowed) "Overlay permission granted" else "Overlay permission required", style = MaterialTheme.typography.bodyMedium)
                    }
                    AnimatedVisibility(!allowed) {
                        Button(onClick = onEnable, modifier = Modifier.fillMaxWidth()) {
                            Text("Grant permission")
                            Spacer(Modifier.width(8.dp))
                            Icon(Icons.Rounded.OpenInNew, contentDescription = null)
                        }
                    }
                }
            }
            ElevatedCard(shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("Notch style", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text("iPhone 13 style · Wide, straight capsule with rounded ends. Waterdrop style is not included.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            ElevatedCard(shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Phone call detection", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(if (callAccess) "System call-state access enabled. VoIP calls use notification access when available." else "Detects cellular ringing and active calls. Island does not read phone numbers.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (!callAccess) Button(onClick = onRequestCallAccess) { Text("Allow") } else Icon(Icons.Rounded.CheckCircle, contentDescription = "Enabled", tint = Color(0xFF31966B))
                }
            }
            ElevatedCard(shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Island behaviour", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text("Auto-expand", fontWeight = FontWeight.Medium); Text("Automatically expand after a trigger", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        Switch(checked = autoExpand, onCheckedChange = onAutoExpand)
                    }
                    Text("Expand delay · $expandDelay sec")
                    Slider(value = expandDelay.toFloat(), onValueChange = { onExpandDelay(it.toInt().coerceIn(1, 10)) }, valueRange = 1f..10f, steps = 8, enabled = autoExpand)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text("Auto-collapse", fontWeight = FontWeight.Medium); Text("Return to collapsed state automatically", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        Switch(checked = autoCollapse, onCheckedChange = onAutoCollapse)
                    }
                    Text("Collapse delay · $collapseDelay sec")
                    Slider(value = collapseDelay.toFloat(), onValueChange = { onCollapseDelay(it.toInt().coerceIn(1, 10)) }, valueRange = 1f..10f, steps = 8, enabled = autoCollapse)
                    Text("States: Collapsed · Compact · Expanded", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.weight(1f))
            Text("ISLAND • VERSION 1.1", modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 12.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, letterSpacing = 1.2.sp)
        }
    }
}

@Composable
private fun IslandMark(modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
        Box(Modifier.width(20.dp).height(9.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black))
    }
}
