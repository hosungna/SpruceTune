package com.hosungna.guitartuner

import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import kotlin.math.roundToInt

// ─────────────────────────────────────────────────────────────────────────────
// AdMob banner — live SpruceTune Banner unit (AdMob publisher pub-2947983745736162).
// The app ID is in AndroidManifest.xml.
// ─────────────────────────────────────────────────────────────────────────────
const val ADMOB_BANNER_UNIT_ID: String = "ca-app-pub-2947983745736162/6559177947"

@Composable
fun TunerScreen(
    settings: TunerSettings,
    selectedIndex: Int,
    tunedMask: Int,
    listening: Boolean,
    reading: PitchReading?,
    holdProgress: Float,
    glow: Float,
    refPlaying: Boolean,
    micError: Boolean,
    onToggleMic: () -> Unit,
    onSelectString: (Int) -> Unit,
    onNextString: () -> Unit,
    onPlayRef: () -> Unit,
    onReset: () -> Unit,
    onToggleLang: () -> Unit,
    onSettingsChange: (TunerSettings) -> Unit,
) {
    val p = LocalPalette.current
    val activeIndex = reading?.stringIndex ?: selectedIndex
    Column(
        Modifier
            .fillMaxSize()
            .background(p.bg)
            .statusBarsPadding()
    ) {
        TopBar(onToggleLang)
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp)
        ) {
            MeterCard(
                settings = settings,
                activeIndex = activeIndex,
                listening = listening,
                reading = reading,
                holdProgress = holdProgress,
                glow = glow,
                refPlaying = refPlaying,
                micError = micError,
                onToggleMic = onToggleMic,
            )
            Spacer(Modifier.height(12.dp))
            GuitarCard(
                settings = settings,
                activeIndex = activeIndex,
                tunedMask = tunedMask,
                onSelectString = onSelectString,
                onNextString = onNextString,
                onPlayRef = onPlayRef,
                onReset = onReset,
            )
            Spacer(Modifier.height(12.dp))
            SettingsPanel(settings = settings, onChange = onSettingsChange)
            Text(
                text = str(R.string.privacy_note),
                color = p.muted,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 12.dp),
            )
        }
        BannerAdView()
    }
}

@Composable
private fun TopBar(onToggleLang: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.Bottom) {
            Text("Spruce", color = p.text, fontSize = 23.sp, fontWeight = FontWeight.Black, letterSpacing = 0.2.sp)
            Text("Tune", color = p.mint, fontSize = 23.sp, fontWeight = FontWeight.Black, letterSpacing = 0.2.sp)
        }
        Box(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(p.card)
                .border(1.dp, p.border, RoundedCornerShape(50))
                .clickable { onToggleLang() }
                .padding(horizontal = 14.dp, vertical = 7.dp),
        ) {
            Text(str(R.string.lang_toggle), color = p.mint, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun StatusPill(listening: Boolean, refPlaying: Boolean) {
    val p = LocalPalette.current
    val label = when {
        refPlaying -> str(R.string.ref_playing)
        listening -> str(R.string.status_listening)
        else -> str(R.string.status_stopped)
    }
    val tint = if (listening || refPlaying) p.mint else p.muted
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(p.cardDeep)
            .border(1.dp, p.border, RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(tint))
        Spacer(Modifier.width(6.dp))
        Text(label, color = tint, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun MeterCard(
    settings: TunerSettings,
    activeIndex: Int,
    listening: Boolean,
    reading: PitchReading?,
    holdProgress: Float,
    glow: Float,
    refPlaying: Boolean,
    micError: Boolean,
    onToggleMic: () -> Unit,
) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(24.dp)
    val cue = Core.cueFor(reading?.cents)
    val inTune = reading?.inTune == true

    val nowTuning = if (settings.preset.chromatic) {
        str(R.string.preset_chromatic) + " · A4 " + settings.a4.roundToInt()
    } else {
        "${Core.STRING_NUMBERS[activeIndex]} · ${Core.stringLabel(settings.preset, activeIndex)}" +
            if (settings.capo > 0) "  (+${settings.capo})" else ""
    }
    val noteText = reading?.noteName ?: "—"
    val hzText = str(R.string.hz_format, reading?.let { Core.formatHz(it.hz) } ?: "—")
    val centsText = str(R.string.cents_format, reading?.let { Core.formatCents(it.cents) } ?: "—")
    val noteColor = when {
        reading == null -> p.muted
        inTune -> p.mint
        else -> p.text
    }
    val centsColor = when {
        reading == null -> p.muted
        inTune -> p.mint
        reading.cents < 0 -> p.amber
        else -> p.sky
    }
    val borderColor = when {
        glow > 0.01f -> p.mint.copy(alpha = 0.35f + 0.65f * glow)
        inTune -> p.mint.copy(alpha = 0.55f)
        else -> p.border
    }

    Box(Modifier.fillMaxWidth()) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(p.card)
                .border(if (glow > 0.01f) 2.dp else 1.dp, borderColor, shape)
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        str(R.string.label_now_tuning).uppercase(),
                        color = p.muted,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.4.sp,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(nowTuning, color = p.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
                StatusPill(listening = listening, refPlaying = refPlaying)
            }
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    noteText,
                    color = noteColor,
                    fontSize = 66.sp,
                    lineHeight = 70.sp,
                    fontWeight = FontWeight.Black,
                    maxLines = 1,
                )
                Spacer(Modifier.weight(1f))
                Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(bottom = 8.dp)) {
                    Text(hzText, color = p.text, fontSize = 21.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    Spacer(Modifier.height(2.dp))
                    Text(centsText, color = centsColor, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
            NeedleGauge(cents = reading?.cents, inTune = inTune)
            Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(str(R.string.gauge_flat), color = p.muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                Text("0", color = p.muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Text(str(R.string.gauge_sharp), color = p.muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            }
            Spacer(Modifier.height(10.dp))
            CueChip(cue = cue, holdProgress = holdProgress, listening = listening, refPlaying = refPlaying)
            Spacer(Modifier.height(12.dp))
            MicButton(listening = listening, onClick = onToggleMic)
            if (micError) {
                Spacer(Modifier.height(8.dp))
                Text(
                    str(R.string.perm_error),
                    color = p.danger,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        if (glow > 0.01f) {
            Box(
                Modifier
                    .matchParentSize()
                    .clip(shape)
                    .background(p.mint.copy(alpha = 0.10f * glow))
            )
        }
    }
}

@Composable
private fun CueChip(cue: Cue?, holdProgress: Float, listening: Boolean, refPlaying: Boolean) {
    val p = LocalPalette.current
    val label = when {
        refPlaying -> str(R.string.ref_playing)
        cue == Cue.TIGHTEN -> str(R.string.cue_tighten)
        cue == Cue.LOOSEN -> str(R.string.cue_loosen)
        cue == Cue.IN_TUNE -> str(R.string.cue_in_tune)
        else -> str(R.string.cue_pluck)
    }
    val fg = when {
        cue == Cue.TIGHTEN -> p.amber
        cue == Cue.LOOSEN -> p.sky
        cue == Cue.IN_TUNE -> p.mint
        else -> p.muted
    }
    val bg = when {
        cue == Cue.TIGHTEN -> p.amber.copy(alpha = 0.14f)
        cue == Cue.LOOSEN -> p.sky.copy(alpha = 0.14f)
        cue == Cue.IN_TUNE -> p.mint.copy(alpha = 0.16f)
        else -> p.cardDeep
    }
    val shape = RoundedCornerShape(16.dp)
    Box(
        Modifier.fillMaxWidth().height(52.dp).clip(shape).background(bg).border(1.dp, fg.copy(alpha = 0.35f), shape)
    ) {
        Text(
            label,
            color = fg,
            fontSize = 21.sp,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.align(Alignment.Center),
            maxLines = 1,
        )
        if (cue == Cue.IN_TUNE && holdProgress > 0f) {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth(holdProgress.coerceIn(0f, 1f))
                    .height(4.dp)
                    .background(p.mint)
            )
        }
    }
}

@Composable
private fun MicButton(listening: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(16.dp)
    val bg = if (listening) p.cardDeep else p.mint
    val fg = if (listening) p.text else p.onMint
    Row(
        Modifier
            .fillMaxWidth()
            .height(54.dp)
            .clip(shape)
            .background(bg)
            .border(1.5.dp, if (listening) p.border else p.mint, shape)
            .clickable { onClick() },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier
                .size(if (listening) 9.dp else 11.dp)
                .clip(if (listening) RoundedCornerShape(2.dp) else CircleShape)
                .background(if (listening) p.danger else p.onMint)
        )
        Spacer(Modifier.width(9.dp))
        Text(
            str(if (listening) R.string.stop_mic else R.string.start_mic),
            color = fg,
            fontSize = 17.sp,
            fontWeight = FontWeight.ExtraBold,
        )
    }
}

@Composable
private fun GuitarCard(
    settings: TunerSettings,
    activeIndex: Int,
    tunedMask: Int,
    onSelectString: (Int) -> Unit,
    onNextString: () -> Unit,
    onPlayRef: () -> Unit,
    onReset: () -> Unit,
) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(24.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(p.card)
            .border(1.dp, p.border, shape)
            .padding(top = 10.dp, bottom = 12.dp, start = 10.dp, end = 10.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                str(R.string.guitar_hint),
                color = p.muted,
                fontSize = 11.sp,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                str(R.string.tuned_count, Core.tunedCount(tunedMask)),
                color = if (tunedMask != 0) p.mint else p.muted,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
        GuitarGraphic(selectedIndex = activeIndex, tunedMask = tunedMask, onSelect = onSelectString)
        Spacer(Modifier.height(4.dp))
        StringButtonRow(
            preset = settings.preset,
            activeIndex = activeIndex,
            tunedMask = tunedMask,
            onSelect = onSelectString,
        )
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            ActionButton(str(R.string.action_next), Modifier.weight(1f), p.text, p.border) { onNextString() }
            ActionButton(str(R.string.action_play_ref), Modifier.weight(1f), p.mint, p.mint.copy(alpha = 0.45f)) { onPlayRef() }
            ActionButton(str(R.string.action_reset), Modifier.weight(1f), p.muted, p.border) { onReset() }
        }
    }
}

@Composable
private fun StringButtonRow(
    preset: TuningPreset,
    activeIndex: Int,
    tunedMask: Int,
    onSelect: (Int) -> Unit,
) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (i in 0 until Core.STRING_COUNT) {
            val tuned = ((tunedMask shr i) and 1) == 1
            val selected = i == activeIndex
            val bg = when {
                selected -> p.mint
                tuned -> p.mint.copy(alpha = 0.16f)
                else -> p.cardDeep
            }
            val fg = when {
                selected -> p.onMint
                tuned -> p.mint
                else -> p.text
            }
            val borderColor = when {
                selected -> p.mint
                tuned -> p.mint.copy(alpha = 0.7f)
                else -> p.border
            }
            val shape = RoundedCornerShape(12.dp)
            Column(
                Modifier
                    .weight(1f)
                    .height(48.dp)
                    .clip(shape)
                    .background(bg)
                    .border(1.dp, borderColor, shape)
                    .clickable { onSelect(i) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    Core.STRING_NUMBERS[i].toString(),
                    color = if (selected) p.onMint.copy(alpha = 0.7f) else p.muted,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
                Text(
                    if (preset.chromatic) Core.noteName(Core.BASE_MIDI[i]) else Core.stringLabel(preset, i),
                    color = fg,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun ActionButton(
    label: String,
    modifier: Modifier,
    fg: Color,
    borderColor: Color,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier
            .height(44.dp)
            .clip(shape)
            .background(p.cardDeep)
            .border(1.dp, borderColor, shape)
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = fg, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsPanel(settings: TunerSettings, onChange: (TunerSettings) -> Unit) {
    val p = LocalPalette.current
    var expanded by rememberSaveable { mutableStateOf(false) }
    val shape = RoundedCornerShape(24.dp)
    val capoText = if (settings.capo == 0) str(R.string.capo_off) else str(R.string.capo_fret, settings.capo)
    val summary = "${presetLabel(settings.preset)} · A4 ${settings.a4.roundToInt()} · $capoText"

    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(p.card)
            .border(1.dp, p.border, shape)
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { expanded = !expanded }.padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Settings, contentDescription = null, tint = p.mint, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(str(R.string.settings_title), color = p.text, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(summary, color = p.muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(
                if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                tint = p.muted,
                modifier = Modifier.size(24.dp),
            )
        }
        if (expanded) {
            Spacer(Modifier.height(8.dp))
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                for (pr in TuningPreset.entries) {
                    Chip(
                        label = presetLabel(pr),
                        selected = settings.preset == pr,
                        onClick = { onChange(settings.copy(preset = pr)) },
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(str(R.string.detect_mode_label), color = p.muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Chip(str(R.string.mode_auto), settings.autoDetect) { onChange(settings.copy(autoDetect = true)) }
                Chip(str(R.string.mode_locked), !settings.autoDetect) { onChange(settings.copy(autoDetect = false)) }
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(str(R.string.calibration_label), color = p.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text(str(R.string.calibration_value, settings.a4.roundToInt()), color = p.mint, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
            Slider(
                value = settings.a4.toFloat(),
                onValueChange = { onChange(settings.copy(a4 = it.roundToInt().toDouble())) },
                valueRange = Core.A4_MIN.toFloat()..Core.A4_MAX.toFloat(),
                steps = (Core.A4_MAX - Core.A4_MIN).toInt() - 1,
                colors = SliderDefaults.colors(thumbColor = p.mint, activeTrackColor = p.mint, inactiveTrackColor = p.border),
                modifier = Modifier.fillMaxWidth().height(36.dp),
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(str(R.string.capo_label), color = p.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text(capoText, color = p.mint, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
            Slider(
                value = settings.capo.toFloat(),
                onValueChange = { onChange(settings.copy(capo = it.roundToInt())) },
                valueRange = 0f..12f,
                steps = 11,
                colors = SliderDefaults.colors(thumbColor = p.mint, activeTrackColor = p.mint, inactiveTrackColor = p.border),
                modifier = Modifier.fillMaxWidth().height(36.dp),
            )
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(str(R.string.auto_advance_label), color = p.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text(str(R.string.auto_advance_hint), color = p.muted, fontSize = 11.sp)
                }
                Switch(
                    checked = settings.autoAdvance,
                    onCheckedChange = { onChange(settings.copy(autoAdvance = it)) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = p.onMint,
                        checkedTrackColor = p.mint,
                        uncheckedThumbColor = p.muted,
                        uncheckedTrackColor = p.cardDeep,
                        uncheckedBorderColor = p.border,
                    ),
                )
            }
        }
    }
}

@Composable
private fun presetLabel(preset: TuningPreset): String = when (preset) {
    TuningPreset.STANDARD -> str(R.string.preset_standard)
    TuningPreset.DROP_D -> str(R.string.preset_drop_d)
    TuningPreset.OPEN_G -> str(R.string.preset_open_g)
    TuningPreset.OPEN_D -> str(R.string.preset_open_d)
    TuningPreset.EB -> str(R.string.preset_eb)
    TuningPreset.CHROMATIC -> str(R.string.preset_chromatic)
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(50)
    Box(
        Modifier
            .clip(shape)
            .background(if (selected) p.mint else p.cardDeep)
            .border(1.dp, if (selected) p.mint else p.border, shape)
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(
            label,
            color = if (selected) p.onMint else p.text,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
fun BannerAdView() {
    val host = LocalHostContext.current
    val p = LocalPalette.current
    Box(
        Modifier.fillMaxWidth().background(p.bg).navigationBarsPadding(),
        contentAlignment = Alignment.Center,
    ) {
        AndroidView(
            modifier = Modifier.fillMaxWidth().height(50.dp),
            factory = {
                AdView(host).apply {
                    setAdSize(AdSize.BANNER)
                    adUnitId = ADMOB_BANNER_UNIT_ID
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                    try {
                        loadAd(AdRequest.Builder().build())
                    } catch (_: Throwable) {
                    }
                }
            }
        )
    }
}
