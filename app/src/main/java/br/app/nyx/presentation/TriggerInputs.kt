package br.app.nyx.presentation

import android.Manifest.permission.*
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.*

@Composable
private fun DeviceValue(label: String, read: suspend () -> String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    fun fetch() {
        busy = true
        scope.launch {
            try {
                message = read()
            } catch (e: TimeoutCancellationException) {
                message = "Sem sinal de localização. Você pode preencher os campos manualmente."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "O aparelho não forneceu esse dado. Preencha manualmente."
            } finally {
                busy = false
            }
        }
    }
    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            if (it[ACCESS_FINE_LOCATION] == true) fetch()
            else message = "Para preencher automaticamente, permita a localização precisa."
        }
    TextButton(
        {
            if (
                context.checkSelfPermission(ACCESS_FINE_LOCATION) ==
                    PackageManager.PERMISSION_GRANTED
            )
                fetch()
            else permission.launch(arrayOf(ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION))
        },
        enabled = !busy,
    ) {
        Text(if (busy) "Buscando…" else label)
    }
    if (message.isNotEmpty())
        Text(message, color = Accent, style = MaterialTheme.typography.bodySmall)
}

@Composable
fun UseCurrentPoint(select: (android.location.Location) -> Unit) {
    val context = LocalContext.current
    DeviceValue("Usar posição atual") {
        val point = currentFix(context)
        if (point == null) "Posição indisponível. Informe as coordenadas abaixo."
        else {
            select(point)
            "Coordenadas preenchidas. Confira o raio abaixo."
        }
    }
}

@Suppress("DEPRECATION")
@Composable
fun UseCurrentWifi(select: (String) -> Unit) {
    val context = LocalContext.current.applicationContext
    DeviceValue("Usar Wi-Fi conectado") {
        val ssid =
            context.getSystemService(WifiManager::class.java)?.connectionInfo?.ssid?.trim('"')
        if (ssid.isNullOrBlank() || ssid == "<unknown ssid>")
            "Rede indisponível. Digite o nome abaixo."
        else {
            select(ssid)
            "Nome da rede preenchido."
        }
    }
}
