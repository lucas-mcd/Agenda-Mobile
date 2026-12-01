package br.app.nyx.presentation

import android.content.Intent
import android.os.*
import android.view.WindowManager
import androidx.activity.compose.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.*
import androidx.lifecycle.lifecycleScope
import br.app.nyx.core.*
import br.app.nyx.domain.*
import dagger.hilt.android.AndroidEntryPoint
import java.time.LocalDateTime
import javax.inject.Inject
import kotlinx.coroutines.launch

@AndroidEntryPoint
class FullScreenAlarmActivity : SecureActivity() {
    @Inject lateinit var store: AgendaStore
    @Inject lateinit var complete: CompleteEventUseCase

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        window.addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or WindowManager.LayoutParams.FLAG_SECURE
        )
        val id =
            intent.getStringExtra("id")
                ?: run {
                    finish()
                    return
                }
        lifecycleScope.launch {
            val event = store.event(id)
            if (id != TEST && (event == null || event.isCompleted)) {
                finish()
                return@launch
            }
            setContent {
                NyxTheme {
                    Surface(Modifier.fillMaxSize(), color = Color.Black) {
                        Column(
                            Modifier.fillMaxSize().systemBarsPadding().padding(28.dp),
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text("CEREON  /  ALARME INADIÁVEL", color = Crimson)
                            Text(
                                if (id == TEST) "Teste de alarme"
                                else if (event?.isPrivate == true) "Compromisso Privado ••••"
                                else event?.title.orEmpty(),
                                fontSize = 34.sp,
                            )
                            Spacer(Modifier.height(32.dp))
                            Slide("Deslize para concluir") {
                                if (event?.isPrivate == true)
                                    authenticate { finishAlarm(id, false) }
                                else finishAlarm(id, false)
                            }
                            Slide("Deslize para adiar 10 min") { finishAlarm(id, true) }
                        }
                    }
                }
            }
        }
    }

    private fun finishAlarm(id: String, snooze: Boolean) {
        lifecycleScope.launch {
            if (id == TEST) {
                if (snooze) (application as NyxApp).alerts.snoozeTest()
            } else if (snooze) store.snooze(id, LocalDateTime.now().plusMinutes(10))
            else complete(id)
            startService(
                Intent(this@FullScreenAlarmActivity, RingingService::class.java)
                    .setAction("DISMISS")
                    .putExtra("id", id)
            )
            getSystemService(android.app.NotificationManager::class.java).cancel(id, 2)
            finish()
        }
    }
}

@Composable
private fun Slide(label: String, done: () -> Unit) {
    var progress by remember { mutableFloatStateOf(0f) }
    Text(label, Modifier.padding(top = 18.dp))
    Slider(
        progress,
        { progress = it },
        onValueChangeFinished = {
            if (progress >= .92f) done()
            progress = 0f
        },
    )
}
