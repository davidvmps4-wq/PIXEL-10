package com.ejemplo.pixelhybridui

import android.Manifest
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat

const val PREFS = "pixel_hybrid"
const val KEY_AUTO = "auto_mode"
const val KEY_PROFILE = "profile"
const val KEY_EDGE = "edge_on"
const val KEY_PILL = "pill_on"
const val KEY_SPLIT = "split_on"
const val KEY_SLOTS = "edge_slots"
const val DEFAULT_SLOTS =
    "com.android.chrome,com.google.android.gm,com.google.android.apps.photos,com.android.settings"
const val FLUIDEZ = "fluidez"
const val AHORRO = "ahorro"

object SystemTuner {
    fun hasSecure(ctx: Context) =
        ctx.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED

    fun hasWriteSettings(ctx: Context) = Settings.System.canWrite(ctx)

    fun hasDndAccess(ctx: Context) =
        ctx.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted

    /** Aplica un perfil. Devuelve false si falta WRITE_SECURE_SETTINGS. */
    fun applyProfile(ctx: Context, profile: String): Boolean {
        if (!hasSecure(ctx)) return false
        val cr = ctx.contentResolver
        val fluid = profile == FLUIDEZ
        return runCatching {
            // Escalas de animación: 0.65x en Máxima Fluidez, 0.5x en Ahorro
            val scale = if (fluid) 0.65f else 0.5f
            Settings.Global.putFloat(cr, Settings.Global.WINDOW_ANIMATION_SCALE, scale)
            Settings.Global.putFloat(cr, Settings.Global.TRANSITION_ANIMATION_SCALE, scale)
            Settings.Global.putFloat(cr, Settings.Global.ANIMATOR_DURATION_SCALE, scale)
            Settings.Global.putInt(cr, "low_power", if (fluid) 0 else 1)

            if (hasWriteSettings(ctx)) {
                // Rango dinámico 60–120 Hz: el sistema sube a 120 al interactuar y baja a 60 en reposo
                Settings.System.putFloat(cr, "min_refresh_rate", 60f)
                Settings.System.putFloat(cr, "peak_refresh_rate", if (fluid) 120f else 60f)

                if (fluid) {
                    Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE,
                        Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC)
                } else {
                    Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE,
                        Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                    Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, 25)
                }
            }

            if (hasDndAccess(ctx)) {
                ctx.getSystemService(NotificationManager::class.java).setInterruptionFilter(
                    if (fluid) NotificationManager.INTERRUPTION_FILTER_ALL
                    else NotificationManager.INTERRUPTION_FILTER_PRIORITY
                )
            }
        }.isSuccess
    }
}

fun openFirst(ctx: Context, vararg intents: Intent): Boolean {
    for (i in intents) {
        try {
            ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return true
        } catch (e: ActivityNotFoundException) {
            // Prueba la siguiente opción
        }
    }
    return false
}

fun setPillComponent(ctx: Context, enabled: Boolean) {
    ctx.packageManager.setComponentEnabledSetting(
        ComponentName(ctx, DynamicPillService::class.java),
        if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
        PackageManager.DONT_KILL_APP
    )
}

fun syncEdge(ctx: Context, enabled: Boolean) {
    val i = Intent(ctx, EdgeOverlayService::class.java)
    if (enabled && Settings.canDrawOverlays(ctx)) ctx.startForegroundService(i)
    else ctx.stopService(i)
}

class MainActivity : ComponentActivity() {

    private val prefs by lazy { getSharedPreferences(PREFS, MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setPillComponent(this, prefs.getBoolean(KEY_PILL, false))

        val openUi = intent.hasExtra("config")
        if (prefs.getBoolean(KEY_AUTO, false) && !openUi) {
            // Modo Automático: aplica la optimización y se cierra. Sin UI ni procesos extra.
            SystemTuner.applyProfile(this, FLUIDEZ)
            syncEdge(this, prefs.getBoolean(KEY_EDGE, false))
            finishAffinity()
            return
        }

        setContent { MaterialTheme { HomeScreen() } }
    }
}

@Composable
private fun HomeScreen() {
    val ctx = LocalContext.current
    val p = remember { ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    var auto by remember { mutableStateOf(p.getBoolean(KEY_AUTO, false)) }
    var profile by remember { mutableStateOf(p.getString(KEY_PROFILE, FLUIDEZ) ?: FLUIDEZ) }
    var edge by remember { mutableStateOf(p.getBoolean(KEY_EDGE, false)) }
    var pill by remember { mutableStateOf(p.getBoolean(KEY_PILL, false)) }
    var split by remember { mutableStateOf(p.getBoolean(KEY_SPLIT, false)) }
    var status by remember { mutableStateOf("") }
    val slots = remember {
        val list = (p.getString(KEY_SLOTS, DEFAULT_SLOTS) ?: DEFAULT_SLOTS).split(",").take(4)
        mutableStateListOf<String>().apply {
            addAll(list)
            while (size < 4) add("")
        }
    }

    val listenerOk = NotificationManagerCompat.getEnabledListenerPackages(ctx)
        .contains(ctx.packageName)

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Pixel Hybrid UI", style = MaterialTheme.typography.headlineMedium)
        if (status.isNotEmpty()) {
            Text(status, style = MaterialTheme.typography.bodySmall)
        }

        SectionTitle("1 · Sistema")
        SwitchRow("Modo automático al abrir (aplica y cierra)", auto) { v ->
            auto = v
            p.edit().putBoolean(KEY_AUTO, v).apply()
        }
        Button(
            onClick = {
                val ok = SystemTuner.applyProfile(ctx, FLUIDEZ)
                if (ok) {
                    profile = FLUIDEZ
                    p.edit().putString(KEY_PROFILE, FLUIDEZ).apply()
                }
                status = if (ok) "Máxima Fluidez aplicada"
                else "Falta WRITE_SECURE_SETTINGS (ver guía ADB)"
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Aplicar optimización ahora") }

        Button(
            onClick = {
                val next = if (profile == FLUIDEZ) AHORRO else FLUIDEZ
                if (SystemTuner.applyProfile(ctx, next)) {
                    profile = next
                    p.edit().putString(KEY_PROFILE, next).apply()
                    status = "Perfil activo: $next"
                } else {
                    status = "Falta WRITE_SECURE_SETTINGS (ver guía ADB)"
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                if (profile == FLUIDEZ) "Modo Concentración → Ahorro Extremo"
                else "Volver a Máxima Fluidez"
            )
        }

        SectionTitle("2 · Barra lateral")
        SwitchRow("Activar pestaña lateral", edge) { v ->
            if (v && !Settings.canDrawOverlays(ctx)) {
                status = "Concede 'Mostrar sobre otras apps' y vuelve a activarlo"
                ctx.startActivity(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${ctx.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } else {
                edge = v
                p.edit().putBoolean(KEY_EDGE, v).apply()
                syncEdge(ctx, v)
            }
        }
        SwitchRow("Abrir en pantalla dividida", split) { v ->
            split = v
            p.edit().putBoolean(KEY_SPLIT, v).apply()
        }
        slots.forEachIndexed { i, s ->
            OutlinedTextField(
                value = s,
                onValueChange = { slots[i] = it.trim() },
                label = { Text("Acceso ${i + 1} (nombre del paquete)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
        Button(onClick = {
            p.edit().putString(KEY_SLOTS, slots.filter { it.isNotBlank() }.joinToString(",")).apply()
            status = "Accesos guardados"
        }) { Text("Guardar accesos") }

        SectionTitle("3 · Píldora de música")
        SwitchRow("Píldora al reproducir multimedia", pill) { v ->
            if (v && !listenerOk) {
                status = "Concede acceso a notificaciones a Pixel Hybrid UI y vuelve a activarlo"
                ctx.startActivity(
                    Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } else {
                pill = v
                p.edit().putBoolean(KEY_PILL, v).apply()
                setPillComponent(ctx, v)
            }
        }

        SectionTitle("4 · Personalización Pixel")
        Button(
            onClick = {
                status = if (openFirst(ctx, Intent(Intent.ACTION_SET_WALLPAPER),
                        Intent(Settings.ACTION_SETTINGS)))
                    "En el selector busca 'Estilo' para iconos temáticos y cuadrícula 5x5"
                else "No se pudo abrir el selector de fondos"
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Fondo de pantalla y estilo") }
        Button(
            onClick = {
                status = if (openFirst(ctx, Intent(Settings.ACTION_DISPLAY_SETTINGS)))
                    "" else "No se pudo abrir Pantalla"
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Resolución de pantalla") }
        Button(
            onClick = {
                status = if (openFirst(ctx, Intent(Settings.ACTION_SETTINGS)))
                    "Busca 'Presionar rápidamente' en Ajustes (la ruta varía según la versión)"
                else "No se pudo abrir Ajustes"
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Presionar rápidamente (doble toque)") }

        SectionTitle("Estado de permisos")
        Text("WRITE_SECURE_SETTINGS: ${mark(SystemTuner.hasSecure(ctx))}")
        Text("WRITE_SETTINGS: ${mark(SystemTuner.hasWriteSettings(ctx))}")
        Text("Mostrar sobre otras apps: ${mark(Settings.canDrawOverlays(ctx))}")
        Text("Acceso a notificaciones: ${mark(listenerOk)}")
        Text("Acceso No Molestar: ${mark(SystemTuner.hasDndAccess(ctx))}")
    }
}

private fun mark(ok: Boolean) = if (ok) "✔" else "✖"

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(top = 12.dp))
}

@Composable
private fun SwitchRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
