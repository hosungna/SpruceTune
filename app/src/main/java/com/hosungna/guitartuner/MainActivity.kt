package com.hosungna.guitartuner

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.content.res.Resources
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.LocaleList
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.ads.MobileAds
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

private const val PREFS_NAME = "sprucetune_prefs"
private const val KEY_SETTINGS = "settings_v1"

/** Host (Activity) context, kept outside the in-app localized context override. */
val LocalHostContext = staticCompositionLocalOf<Context> { error("Host context not provided") }

/**
 * Every visible label is read through this wrapper, built from a Context resolved for the
 * chosen in-app language (KO/EN) — never through Compose's stringResource resource cache.
 */
class LocalizedStrings(private val res: Resources) {
    fun get(id: Int, vararg args: Any): String =
        if (args.isEmpty()) res.getString(id) else res.getString(id, *args)
}

val LocalStrings = staticCompositionLocalOf<LocalizedStrings> { error("Localized strings not provided") }

/** Composable shorthand: the string for the active in-app language (KO or EN). */
@Composable
@ReadOnlyComposable
fun str(id: Int, vararg args: Any): String = LocalStrings.current.get(id, *args)

private enum class PermDialog { RATIONALE, BLOCKED }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        try {
            MobileAds.initialize(this) {}
        } catch (_: Throwable) {
            // Test/placeholder AdMob ID: the app keeps working without ads.
        }
        setContent {
            GuitarTunerTheme {
                GuitarTunerApp()
            }
        }
    }
}

@Composable
fun GuitarTunerApp() {
    val hostContext = LocalContext.current
    val activity = hostContext as? Activity
    val prefs = remember { hostContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var settings by remember { mutableStateOf(loadSettings(prefs)) }
    var selectedIndex by rememberSaveable { mutableIntStateOf(0) }
    var tunedMask by rememberSaveable { mutableIntStateOf(0) }

    var listening by remember { mutableStateOf(false) }
    var lastFrame by remember { mutableStateOf<PitchFrame?>(null) }
    var reading by remember { mutableStateOf<PitchReading?>(null) }
    var holdProgress by remember { mutableFloatStateOf(0f) }
    var micError by remember { mutableStateOf(false) }
    var refPlaying by remember { mutableStateOf(false) }

    val glowAnim = remember { Animatable(0f) }
    val engine = remember { TunerAudioEngine() }
    val tonePlayer = remember { TonePlayer() }
    val tracker = remember { LockInTracker() }

    var askedOnce by rememberSaveable { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<PermDialog?>(null) }

    fun updateSettings(s: TunerSettings) {
        settings = s
        prefs.edit().putString(KEY_SETTINGS, Core.settingsToString(s)).apply()
    }

    fun stopListening() {
        engine.stop()
        listening = false
        lastFrame = null
        reading = null
        holdProgress = 0f
        tracker.reset()
        refPlaying = false
        tonePlayer.stop()
    }

    fun startListening() {
        micError = false
        tonePlayer.stop()
        refPlaying = false
        val ok = engine.start()
        if (ok) {
            listening = true
            lastFrame = null
            tracker.reset()
            holdProgress = 0f
        } else {
            listening = false
            micError = true
        }
    }

    fun openAppSettings() {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", hostContext.packageName, null)
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            hostContext.startActivity(intent)
        } catch (_: Throwable) {
        }
    }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            startListening()
        } else {
            val canAsk = activity != null &&
                ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.RECORD_AUDIO)
            dialog = if (canAsk) PermDialog.RATIONALE else PermDialog.BLOCKED
        }
    }

    fun onToggleMic() {
        if (listening) {
            stopListening()
            return
        }
        val granted = ContextCompat.checkSelfPermission(hostContext, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        when {
            granted -> startListening()
            !askedOnce -> {
                askedOnce = true
                permLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
            activity != null &&
                ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.RECORD_AUDIO) ->
                dialog = PermDialog.RATIONALE
            else -> dialog = PermDialog.BLOCKED
        }
    }

    DisposableEffect(Unit) {
        engine.onFrame = { frame -> mainHandler.post { lastFrame = frame } }
        onDispose {
            engine.onFrame = null
            engine.stop()
            tonePlayer.stop()
        }
    }

    // Every detector frame (25/s) → resolve cents against tuning, run lock-in.
    val glow = glowAnim.value

    LaunchedEffect(lastFrame) {
        val f = lastFrame
        if (!listening || f == null || refPlaying) {
            reading = null
            holdProgress = 0f
            tracker.reset()
            return@LaunchedEffect
        }
        val r = Core.analyzePitch(f.frequencyHz, settings, selectedIndex)
        reading = r
        val now = SystemClock.uptimeMillis()
        val locked = tracker.update(r, now)
        holdProgress = tracker.holdProgress(now).toFloat()
        if (locked) {
            val idx = r.stringIndex
            val newMask = tunedMask or (1 shl idx)
            tunedMask = newMask
            tonePlayer.playChime()
            try {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            } catch (_: Throwable) {
            }
            scope.launch {
                glowAnim.snapTo(1f)
                glowAnim.animateTo(0f, animationSpec = tween(durationMillis = 1100))
            }
            if (settings.autoAdvance) {
                selectedIndex = Core.nextUntuned(Core.tunedArray(newMask), idx)
            }
        }
    }

    val onSettingsChange: (TunerSettings) -> Unit = { s ->
        val targetsChanged = s.preset != settings.preset || s.a4 != settings.a4 || s.capo != settings.capo
        updateSettings(s)
        if (targetsChanged) {
            tunedMask = 0
            tracker.reset()
            holdProgress = 0f
        }
    }

    CompositionLocalProvider(LocalHostContext provides hostContext) {
        LocalizedContent(settings.lang) {
            TunerScreen(
                settings = settings,
                selectedIndex = selectedIndex,
                tunedMask = tunedMask,
                listening = listening,
                reading = reading,
                holdProgress = holdProgress,
                glow = glow,
                refPlaying = refPlaying,
                micError = micError,
                onToggleMic = { onToggleMic() },
                onSelectString = { idx -> selectedIndex = idx },
                onNextString = {
                    selectedIndex = Core.nextUntuned(Core.tunedArray(tunedMask), reading?.stringIndex ?: selectedIndex)
                },
                onPlayRef = {
                    val hz = Core.targetHz(settings.preset, selectedIndex, settings.a4, settings.capo)
                    tonePlayer.playReference(hz)
                    refPlaying = true
                    scope.launch {
                        delay(1750)
                        refPlaying = false
                    }
                },
                onReset = {
                    tunedMask = 0
                    selectedIndex = 0
                    tracker.reset()
                    holdProgress = 0f
                },
                onToggleLang = {
                    updateSettings(settings.copy(lang = if (settings.lang == Lang.EN) Lang.KO else Lang.EN))
                },
                onSettingsChange = onSettingsChange,
            )

            when (dialog) {
                PermDialog.RATIONALE -> AlertDialog(
                    onDismissRequest = { dialog = null },
                    containerColor = TunerPalette.card,
                    titleContentColor = TunerPalette.text,
                    textContentColor = TunerPalette.muted,
                    title = { Text(str(R.string.perm_rationale_title), fontWeight = FontWeight.Bold) },
                    text = { Text(str(R.string.perm_rationale_body), fontSize = 14.sp, lineHeight = 20.sp) },
                    confirmButton = {
                        TextButton(onClick = { dialog = null; permLauncher.launch(Manifest.permission.RECORD_AUDIO) }) {
                            Text(str(R.string.perm_allow), color = TunerPalette.mint, fontWeight = FontWeight.Bold)
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { dialog = null }) {
                            Text(str(R.string.perm_cancel), color = TunerPalette.muted)
                        }
                    },
                )

                PermDialog.BLOCKED -> AlertDialog(
                    onDismissRequest = { dialog = null },
                    containerColor = TunerPalette.card,
                    titleContentColor = TunerPalette.text,
                    textContentColor = TunerPalette.muted,
                    title = { Text(str(R.string.perm_denied_title), fontWeight = FontWeight.Bold) },
                    text = { Text(str(R.string.perm_denied_body), fontSize = 14.sp, lineHeight = 20.sp) },
                    confirmButton = {
                        TextButton(onClick = { dialog = null; openAppSettings() }) {
                            Text(str(R.string.perm_settings), color = TunerPalette.mint, fontWeight = FontWeight.Bold)
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { dialog = null }) {
                            Text(str(R.string.perm_cancel), color = TunerPalette.muted)
                        }
                    },
                )

                null -> Unit
            }
        }
    }
}

/**
 * Wraps the UI in the chosen in-app language (KO or EN) so it switches live on every phone:
 * the Configuration carries the explicit Locale AND LocaleList and is provided via both
 * LocalConfiguration and LocalContext, every label goes through LocalStrings, and key(lang)
 * discards the previous language's composition so no remembered text survives.
 */
@Composable
fun LocalizedContent(lang: Lang, content: @Composable () -> Unit) {
    val hostContext = LocalHostContext.current
    val config = remember(lang, hostContext) {
        val locale = if (lang == Lang.KO) Locale.KOREAN else Locale.ENGLISH
        Configuration(hostContext.resources.configuration).apply {
            setLocale(locale)
            setLocales(LocaleList(locale))
        }
    }
    val localized = remember(lang, hostContext, config) {
        hostContext.createConfigurationContext(config)
    }
    val strings = remember(localized) { LocalizedStrings(localized.resources) }
    CompositionLocalProvider(
        LocalContext provides localized,
        androidx.compose.ui.platform.LocalConfiguration provides config,
        LocalStrings provides strings
    ) {
        key(lang) { content() }
    }
}

private fun loadSettings(prefs: android.content.SharedPreferences): TunerSettings {
    val saved = prefs.getString(KEY_SETTINGS, null)
    if (!saved.isNullOrEmpty()) return Core.settingsFromString(saved)
    val defaultLang = if (Locale.getDefault().language == "ko") Lang.KO else Lang.EN
    return TunerSettings(lang = defaultLang)
}
