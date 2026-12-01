package br.app.nyx.presentation

import android.Manifest.permission.*
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.*
import br.app.nyx.core.*

@Composable
fun SettingsPage(a: MainActivity, state: ScreenState, dispatch: (Action) -> Unit) {
    val app = a.application as NyxApp
    val uri = Uri.parse("package:" + a.packageName)
    fun settings(action: String) {
        runCatching { a.startActivity(Intent(action, uri)) }
            .onFailure { a.toast("Opção indisponível neste aparelho.") }
    }
    val request =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            app.refresh()
            if (it.values.any { ok -> !ok })
                a.toast("Permissão não concedida. Você pode alterá-la nos ajustes do aparelho.")
        }
    val export =
        rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/json")
        ) {
            it?.let { u -> dispatch(Action.Export(u)) }
        }
    val restore =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
            it?.let { u -> dispatch(Action.Restore(u)) }
        }
    var confirm by remember { mutableStateOf("") }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Heading("Cereon Agenda", "Ajustes")
        Panel {
            Text("Alertas", style = MaterialTheme.typography.titleLarge)
            if (Build.VERSION.SDK_INT >= 33)
                OutlinedButton({ request.launch(arrayOf(POST_NOTIFICATIONS)) }) {
                    Text("Permitir notificações")
                }
            if (Build.VERSION.SDK_INT >= 31)
                OutlinedButton({ settings(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM) }) {
                    Text("Alarmes exatos")
                }
            if (Build.VERSION.SDK_INT >= 34)
                OutlinedButton({ settings(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT) }) {
                    Text("Alertas em tela cheia")
                }
            Button({
                if (!a.notifyAllowed()) a.toast("Habilite as notificações para testar.")
                else {
                    app.alerts.test()
                    a.toast(
                        if (app.alerts.exact()) "Alarme agendado para daqui a 6 segundos."
                        else "Teste agendado com horário aproximado."
                    )
                }
            }) {
                Text("Testar alarme crítico")
            }
        }
        Panel {
            Text("Câmera e localização", style = MaterialTheme.typography.titleLarge)
            Text(
                "A localização precisa permite identificar a rede Wi-Fi e avisar quando você chegar a um local salvo.",
                color = Muted,
            )
            OutlinedButton({ request.launch(arrayOf(CAMERA)) }) { Text("Câmera") }
            OutlinedButton({
                request.launch(arrayOf(ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION))
            }) {
                Text("Localização precisa")
            }
            if (Build.VERSION.SDK_INT >= 29)
                OutlinedButton({
                    if (!a.allowed(ACCESS_FINE_LOCATION))
                        a.toast("Permita primeiro a localização precisa.")
                    else if (Build.VERSION.SDK_INT == 29)
                        request.launch(arrayOf(ACCESS_BACKGROUND_LOCATION))
                    else {
                        a.toast("Em Permissões → Localização, selecione Permitir o tempo todo.")
                        settings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                    }
                }) {
                    Text("Localização em segundo plano")
                }
            TextButton({ settings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS) }) {
                Text("Abrir ajustes do aplicativo")
            }
        }
        Panel {
            Text("Backup local", style = MaterialTheme.typography.titleLarge)
            Text(
                "O JSON inclui todos os eventos, textos e imagens, inclusive itens privados. Guarde o arquivo em local protegido.",
                color = Muted,
            )
            OutlinedButton({ confirm = "export" }, enabled = state.categories.isNotEmpty()) {
                Text("Exportar JSON")
            }
            OutlinedButton({ confirm = "restore" }, enabled = state.categories.isNotEmpty()) {
                Text("Restaurar JSON")
            }
        }
    }
    if (confirm.isNotEmpty())
        AlertDialog(
            onDismissRequest = { confirm = "" },
            title = {
                Text(
                    if (confirm == "export") "Exportar agenda completa?" else "Substituir a agenda?"
                )
            },
            text = {
                Text(
                    if (confirm == "export") "O arquivo poderá ser lido sem biometria."
                    else
                        "A restauração substitui os dados locais pelo conteúdo do arquivo escolhido."
                )
            },
            confirmButton = {
                TextButton({
                    val exporting = confirm == "export"
                    confirm = ""
                    val proceed: () -> Unit = {
                        if (exporting) export.launch("Cereon Agenda.json")
                        else
                            restore.launch(
                                arrayOf("application/json", "application/*", "text/plain")
                            )
                    }
                    if (state.entries.any { it.event.isPrivate }) a.authenticate(proceed)
                    else proceed()
                }) {
                    Text("Continuar")
                }
            },
            dismissButton = { TextButton({ confirm = "" }) { Text("Cancelar") } },
        )
}
