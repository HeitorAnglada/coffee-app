package com.heitoranglada.coffeeapp.ui.backup

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.heitoranglada.coffeeapp.data.backup.BackupCounts
import com.heitoranglada.coffeeapp.data.backup.BackupException
import com.heitoranglada.coffeeapp.data.backup.BackupManager
import com.heitoranglada.coffeeapp.ui.appViewModelFactory
import com.heitoranglada.coffeeapp.ui.components.BigPillButton
import com.heitoranglada.coffeeapp.ui.components.BloomSwitch
import com.heitoranglada.coffeeapp.ui.components.CircleIconButton
import com.heitoranglada.coffeeapp.ui.components.Eyebrow
import com.heitoranglada.coffeeapp.ui.components.TextAction
import com.heitoranglada.coffeeapp.ui.components.bouncyClick
import com.heitoranglada.coffeeapp.ui.components.enterCascade
import com.heitoranglada.coffeeapp.ui.journal.shortDay
import com.heitoranglada.coffeeapp.ui.theme.Bloom
import com.heitoranglada.coffeeapp.ui.theme.BloomType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class BackupUiState(val busy: Boolean = false, val message: String? = null, val share: Uri? = null)

class BackupViewModel(private val backup: BackupManager) : ViewModel() {
    val counts: StateFlow<BackupCounts?> = backup.counts.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val reminder = backup.reminder
    private val _state = MutableStateFlow(BackupUiState())
    val state: StateFlow<BackupUiState> = _state.asStateFlow()

    fun fileName(): String = backup.fileName()
    fun setReminder(on: Boolean) = backup.setReminder(on)

    private fun work(failure: String, block: suspend () -> BackupUiState) {
        if (_state.value.busy) return
        _state.value = BackupUiState(busy = true)
        viewModelScope.launch {
            _state.value = try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: BackupException) {
                BackupUiState(message = e.message)
            } catch (e: Exception) {
                BackupUiState(message = failure)
            }
        }
    }

    fun prepareShare() = work("Não consegui montar a cópia. Veja se há espaço livre no celular.") {
        BackupUiState(share = backup.createShareable())
    }

    /** [opened] = a tela de compartilhar abriu (o Android não conta se a pessoa concluiu o envio). */
    fun shareHandled(opened: Boolean) {
        if (opened) backup.markDone()
        _state.value = BackupUiState(message = if (opened) null else "Nenhum app para compartilhar. Use Salvar em uma pasta.")
    }

    fun saveTo(uri: Uri) = work("Não consegui gravar nessa pasta.") {
        backup.writeTo(uri)
        backup.markDone()
        BackupUiState(message = "Cópia salva.")
    }

    fun restore(uri: Uri) = work("Não consegui ler esse arquivo.") { BackupUiState(message = restoredMessage(backup.restore(uri))) }
}

private fun plural(n: Int, one: String, many: String) = "$n ${if (n == 1) one else many}".takeIf { n > 0 }

fun restoredMessage(c: BackupCounts): String {
    val parts = listOfNotNull(
        plural(c.recipes, "receita", "receitas"),
        plural(c.brews, "preparo", "preparos"),
        plural(c.beans, "grão", "grãos"),
        plural(c.photos, "foto", "fotos"),
    )
    if (parts.isEmpty()) return "Tudo o que estava na cópia já está aqui."
    return "Pronto! Chegaram " + if (parts.size == 1) "${parts[0]}." else parts.dropLast(1).joinToString(", ") + " e ${parts.last()}."
}

private fun share(context: Context, uri: Uri): Boolean {
    val send = Intent(Intent.ACTION_SEND)
        .setType("application/zip")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = android.content.ClipData.newRawUri(null, uri)
    return try {
        context.startActivity(Intent.createChooser(send, "Guardar a cópia em"))
        true
    } catch (e: ActivityNotFoundException) {
        false
    }
}

@Composable
fun BackupScreen(onBack: () -> Unit, vm: BackupViewModel = viewModel(factory = appViewModelFactory { BackupViewModel(it.backup) })) {
    val counts by vm.counts.collectAsStateWithLifecycle()
    val reminder by vm.reminder.collectAsStateWithLifecycle()
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val saveFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri -> uri?.let(vm::saveTo) }
    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::restore) }

    LaunchedEffect(state.share) { state.share?.let { vm.shareHandled(share(context, it)) } }

    Column(
        Modifier
            .fillMaxSize()
            .background(Bloom.Cream)
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(start = 18.dp, end = 18.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(Modifier.height(64.dp), verticalAlignment = Alignment.CenterVertically) {
            CircleIconButton(Icons.AutoMirrored.Filled.ArrowBack, "Voltar", onBack, size = 46.dp)
        }
        Text(
            buildAnnotatedString {
                append("Seu café,\n")
                withStyle(SpanStyle(color = Bloom.Terra)) { append("bem guardado.") }
            },
            style = BloomType.display(44.sp, -0.035f),
            color = Bloom.Ink,
            modifier = Modifier.enterCascade(0),
        )
        Text(
            "Tudo fica só no seu celular, sem conta. Guarde uma cópia para não perder nada se trocar de aparelho.",
            style = BloomType.body,
            color = Bloom.Body,
            modifier = Modifier.enterCascade(1),
        )
        Column(
            Modifier.fillMaxWidth().enterCascade(2).clip(RoundedCornerShape(28.dp)).background(Bloom.Mustard).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Eyebrow("Na cópia vai", color = Bloom.Ink)
            val c = counts ?: BackupCounts()
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf(c.recipes to "receitas", c.brews to "preparos", c.beans to "grãos", c.photos to "fotos").forEach { (n, label) ->
                    Column {
                        Text("$n", style = BloomType.display(36.sp), color = Bloom.Ink)
                        Text(label, style = BloomType.chip, color = Bloom.Ink)
                    }
                }
            }
            BigPillButton(
                if (state.busy) "Um instante…" else "Guardar uma cópia",
                vm::prepareShare,
                enabled = !state.busy,
                leading = { Icon(Icons.Outlined.FileUpload, null, tint = Bloom.Peach, modifier = Modifier.size(24.dp)) },
            )
            Text(
                "Você escolhe onde: Drive, WhatsApp, e-mail…",
                style = BloomType.bodySmall,
                color = Bloom.Ink,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            TextAction("Salvar em uma pasta do celular", { runCatching { saveFile.launch(vm.fileName()) } }, Modifier.align(Alignment.CenterHorizontally))
        }
        AnimatedVisibility(state.message != null) {
            Text(
                state.message.orEmpty(),
                style = BloomType.body.copy(fontWeight = FontWeight.SemiBold),
                color = Bloom.Cream,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(Bloom.Ink)
                    .padding(horizontal = 18.dp, vertical = 14.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        Row(
            Modifier
                .fillMaxWidth()
                .enterCascade(3)
                // Alguns apps (como o WhatsApp) entregam o arquivo sem dizer que é um zip.
                .bouncyClick(enabled = !state.busy, pressedScale = 0.97f, onClickLabel = "Trazer de uma cópia") { runCatching { openFile.launch(arrayOf("*/*")) } }
                .clip(RoundedCornerShape(28.dp))
                .border(2.dp, Bloom.Ink, RoundedCornerShape(28.dp))
                .padding(horizontal = 20.dp, vertical = 18.dp)
                .semantics { role = Role.Button },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(Icons.Outlined.FileDownload, null, tint = Bloom.Ink, modifier = Modifier.size(28.dp))
            Column {
                Text("Trazer de uma cópia", style = BloomType.display(19.sp, -0.01f), color = Bloom.Ink)
                Text("Junta com o que já está aqui, sem apagar nada.", style = BloomType.bodySmall.copy(fontSize = 14.sp), color = Bloom.Body, modifier = Modifier.padding(top = 4.dp))
            }
        }
        Row(
            Modifier.fillMaxWidth().enterCascade(4).clip(RoundedCornerShape(22.dp)).background(Bloom.Sand).padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Me lembrar uma vez por mês", style = BloomType.body.copy(fontWeight = FontWeight.SemiBold), color = Bloom.Ink)
                Text(
                    reminder.lastBackupAt?.let { "Última cópia: ${shortDay(it)}" } ?: "Você ainda não guardou nenhuma cópia.",
                    style = BloomType.bodySmall,
                    color = Bloom.Body,
                )
            }
            BloomSwitch(reminder.enabled, vm::setReminder, track = Bloom.Terra, thumb = Bloom.Cream)
        }
        Spacer(Modifier.height(4.dp))
    }
}
