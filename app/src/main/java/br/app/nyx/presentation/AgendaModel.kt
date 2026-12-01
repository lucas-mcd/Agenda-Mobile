package br.app.nyx.presentation

import android.net.Uri
import androidx.lifecycle.*
import br.app.nyx.domain.*
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.*
import javax.inject.Inject
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

data class ScreenState(
    val entries: List<Entry> = emptyList(),
    val categories: List<Category> = emptyList(),
    val shifts: List<Shift> = emptyList(),
)

sealed interface Action {
    data class Save(
        val e: Event,
        val a: Attachment? = null,
        val photos: List<Attachment> = emptyList(),
    ) : Action

    data class Complete(val id: String, val notes: String = "") : Action

    data class Delay(val day: LocalDate, val minutes: Long) : Action

    data class Attach(val attachment: Attachment) : Action

    data class Pay(val id: String) : Action

    data class Delete(val id: String) : Action

    data class Export(val uri: Uri) : Action

    data class Restore(val uri: Uri) : Action

    data object ClearSummary : Action
}

@HiltViewModel
class AgendaModel
@Inject
constructor(
    private val store: AgendaStore,
    private val complete: CompleteEventUseCase,
    private val domino: DominoRescheduleUseCase,
    private val backup: AgendaArchive,
) : ViewModel() {
    private val shifts = MutableStateFlow(emptyList<Shift>())
    val state =
        combine(store.entries, store.categories, shifts, ::ScreenState)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ScreenState())
    private val messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val effects = messages.asSharedFlow()

    fun dispatch(action: Action) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val message =
                    when (action) {
                        is Action.Save -> {
                            store.save(action.e, action.a, action.photos)
                            "Salvo na agenda"
                        }
                        is Action.Complete -> {
                            complete(action.id, action.notes)
                            "Conclusão registrada"
                        }
                        is Action.Delay -> {
                            shifts.value = domino(action.day, action.minutes)
                            if (shifts.value.isEmpty()) "Nenhum compromisso flexível no período"
                            else "Horários ajustados"
                        }
                        is Action.Attach -> {
                            store.attach(action.attachment)
                            "Documento anexado"
                        }
                        is Action.Pay -> {
                            store.pay(action.id)
                            "Pagamento registrado"
                        }
                        is Action.Delete -> {
                            store.remove(action.id)
                            "Compromisso excluído"
                        }
                        is Action.Export -> {
                            backup.exportTo(action.uri.toString())
                            "Backup exportado"
                        }
                        is Action.Restore -> {
                            backup.restoreFrom(action.uri.toString())
                            "Backup restaurado"
                        }
                        Action.ClearSummary -> {
                            shifts.value = emptyList()
                            return@launch
                        }
                    }
                messages.emit(message)
            } catch (e: Exception) {
                messages.emit(e.localizedMessage ?: "Falha ao executar a operação")
            }
        }
    }
}
