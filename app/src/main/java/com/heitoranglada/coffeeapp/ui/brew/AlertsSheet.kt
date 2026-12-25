package com.heitoranglada.coffeeapp.ui.brew

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Vibration
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.heitoranglada.coffeeapp.CoffeeApplication
import com.heitoranglada.coffeeapp.brewing.AlertSettings
import com.heitoranglada.coffeeapp.brewing.VoiceStatus
import com.heitoranglada.coffeeapp.ui.components.BigPillButton
import com.heitoranglada.coffeeapp.ui.components.BloomSwitch
import com.heitoranglada.coffeeapp.ui.components.CircleIconButton
import com.heitoranglada.coffeeapp.ui.components.bouncyClick
import com.heitoranglada.coffeeapp.ui.theme.Bloom
import com.heitoranglada.coffeeapp.ui.theme.BloomType
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** "Como eu te aviso?": voz, bipe, vibração e antecedência. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlertsSheet(app: CoffeeApplication, onDismiss: () -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val settings by app.alerts.state.collectAsStateWithLifecycle()
    val voice by app.brewing.alerter.voice.collectAsStateWithLifecycle()
    var demo by remember { mutableStateOf<Job?>(null) }
    var muted by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        app.brewing.alerter.prepare()
        muted = app.brewing.alerter.isMuted
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheet,
        containerColor = Bloom.Cream,
        contentColor = Bloom.Ink,
        scrimColor = Bloom.Ink.copy(alpha = 0.55f),
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        dragHandle = null,
    ) {
        AlertsContent(
            settings = settings,
            voiceAvailable = voice != VoiceStatus.UNAVAILABLE,
            muted = muted && settings.anySound,
            onChange = app.alerts::set,
            onDemo = {
                muted = app.brewing.alerter.isMuted
                demo?.cancel()
                demo = scope.launch { app.brewing.alerter.demo(app.alerts.state.value) }
            },
            onClose = { scope.launch { sheet.hide() }.invokeOnCompletion { onDismiss() } },
        )
    }
}

@Composable
fun AlertsContent(
    settings: AlertSettings,
    voiceAvailable: Boolean,
    muted: Boolean,
    onChange: (AlertSettings) -> Unit,
    onDemo: () -> Unit,
    onClose: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                buildAnnotatedString {
                    append("Como eu te ")
                    withStyle(SpanStyle(color = Bloom.Terra)) { append("aviso?") }
                },
                style = BloomType.display(34.sp),
                color = Bloom.Ink,
                modifier = Modifier.weight(1f),
            )
            CircleIconButton(Icons.Filled.Close, "Fechar", onClose, size = 46.dp)
        }
        Text("Deixe o celular na bancada. Você não precisa olhar para ele.", style = BloomType.body, color = Bloom.Body, modifier = Modifier.padding(bottom = 6.dp))
        AlertOption(
            Icons.Outlined.RecordVoiceOver,
            "Voz",
            if (voiceAvailable) "Diz o que fazer e até quanto despejar." else "Seu celular está sem a voz em português. Instale em Configurações, em Conversão de texto em voz.",
            settings.voice && voiceAvailable,
        ) { if (voiceAvailable) onChange(settings.copy(voice = it)) }
        AlertOption(Icons.Outlined.NotificationsActive, "Bipe", "3, 2, 1 e um toque na hora do despejo.", settings.beep) { onChange(settings.copy(beep = it)) }
        AlertOption(Icons.Outlined.Vibration, "Vibração forte", "Dá para sentir com o celular no bolso.", settings.vibrate) { onChange(settings.copy(vibrate = it)) }
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Bloom.Sand).padding(start = 16.dp, end = 10.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Avisar antes do despejo", style = BloomType.body.copy(fontWeight = FontWeight.SemiBold), color = Bloom.Ink, modifier = Modifier.weight(1f))
            AlertSettings.leads.forEach { s -> LeadChip(s, settings.leadSeconds == s) { onChange(settings.copy(leadSeconds = s)) } }
        }
        if (muted) {
            Text(
                "O volume de mídia do celular está no zero: aumente para ouvir.",
                style = BloomType.body.copy(fontWeight = FontWeight.SemiBold),
                color = Bloom.Ink,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Bloom.Mustard).padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
        BigPillButton(
            if (settings.anySound) "Ouvir um exemplo" else "Sentir um exemplo",
            onDemo,
            Modifier.padding(top = 4.dp),
            enabled = settings.anySound || settings.vibrate,
            leading = { Icon(Icons.Filled.PlayArrow, null, tint = Bloom.Terra, modifier = Modifier.size(26.dp)) },
        )
    }
}

@Composable
private fun LeadChip(seconds: Int, on: Boolean, onClick: () -> Unit) {
    val bg by animateColorAsState(if (on) Bloom.Ink else Bloom.White, label = "lead-bg")
    // A área de toque é maior que a pílula.
    Box(
        Modifier.height(48.dp).padding(horizontal = 3.dp).bouncyClick(onClickLabel = "$seconds segundos antes", onClick = onClick).semantics {
            role = Role.RadioButton
            selected = on
        },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.height(34.dp).clip(RoundedCornerShape(50)).background(bg).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
            Text("$seconds s", style = BloomType.chip, color = if (on) Bloom.Cream else Bloom.Ink)
        }
    }
}

@Composable
private fun AlertOption(icon: ImageVector, title: String, text: String, on: Boolean, onChange: (Boolean) -> Unit) {
    val badge by animateColorAsState(if (on) Bloom.Terra else Bloom.Sand, label = "alert-badge")
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Bloom.White).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(46.dp).clip(CircleShape).background(badge), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Bloom.Ink, modifier = Modifier.size(24.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = BloomType.display(18.sp, -0.01f), color = Bloom.Ink)
            Text(text, style = BloomType.bodySmall, color = Bloom.Muted, modifier = Modifier.padding(top = 3.dp))
        }
        BloomSwitch(on, onChange, track = Bloom.Terra, thumb = Bloom.Cream)
    }
}
