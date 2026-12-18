package studio.pureblack.ui

import studio.pureblack.localized

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.IntentSender
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import studio.pureblack.StudioApp
import studio.pureblack.library.*

val LocalDeleteTrack = staticCompositionLocalOf<((Track) -> Unit)?> { null }

enum class DeleteStage { Idle, Confirm, Working, Consent, Permission, Choose, Waiting, Finishing, Error }

class TrackDeletionModel(application: Application, private val saved: SavedStateHandle) : AndroidViewModel(application) {
    private val app = application as StudioApp
    val stage = saved.getStateFlow("stage", DeleteStage.Idle)
    val title get() = saved.get<String>("title").orEmpty()
    val message get() = saved.get<String>("error").orEmpty()
    val sender get() = requireNotNull(saved.get<IntentSender>("sender"))
    private val uri get() = Uri.parse(requireNotNull(saved.get<String>("uri")))
    private fun step(s: DeleteStage) { saved["stage"] = s }
    init {
        when (stage.value) {
            DeleteStage.Finishing -> finish()
            DeleteStage.Working -> fail(localized("Operation interrupted. Refresh the library and check the file.", "Операция была прервана. Обновите библиотеку и проверьте файл."))
            else -> Unit
        }
    }
    fun select(t: Track) {
        if (stage.value != DeleteStage.Idle) return
        saved["uri"] = t.uri
        saved["title"] = t.title
        saved["aliases"] = arrayListOf(t.uri)
        step(DeleteStage.Working)
        viewModelScope.launch {
            try {
                val system = sharedDeleteConsent(app, uri)
                if (system == null) step(DeleteStage.Confirm) else {
                    saved["aliases"] = deletionAliases(app, uri, app.dao.tracks())
                    saved["sender"] = system
                    saved["systemDeletes"] = true
                    step(DeleteStage.Consent)
                }
            } catch (e: Exception) { fail(e.localizedMessage ?: localized("Could not request file deletion", "Не удалось запросить удаление файла")) }
        }
    }
    fun cancel() { step(DeleteStage.Idle) }
    fun fail(text: String) { saved["error"] = text; step(DeleteStage.Error) }
    fun waiting() { step(DeleteStage.Waiting) }
    fun perform(retry: Boolean = false) {
        if (stage.value == DeleteStage.Working) return
        step(DeleteStage.Working)
        viewModelScope.launch {
            try {
                if (!retry) saved["aliases"] = deletionAliases(app, uri, app.dao.tracks())
                when (val result = deleteAudioFile(app, uri)) {
                    DeleteResult.Deleted -> finish()
                    is DeleteResult.Consent -> {
                        check(!retry) { localized("The system denied file deletion", "Система не разрешила удалить файл") }
                        saved["sender"] = result.sender
                        saved["systemDeletes"] = result.systemDeletes
                        step(DeleteStage.Consent)
                    }
                    DeleteResult.LegacyPermission -> {
                        check(!retry) { localized("File access denied", "Доступ к файлу не предоставлен") }
                        step(DeleteStage.Permission)
                    }
                    DeleteResult.ChooseDocument -> {
                        check(!retry) { localized("The file manager granted read-only access", "Проводник предоставил доступ только для чтения") }
                        step(DeleteStage.Choose)
                    }
                }
            } catch (e: Exception) { fail(e.localizedMessage ?: localized("Could not delete the file", "Не удалось удалить файл")) }
        }
    }
    fun systemResult(approved: Boolean) {
        if (!approved) cancel() else if (saved.get<Boolean>("systemDeletes") == true) finish() else perform(true)
    }
    fun picked(result: Uri?) {
        if (result == null) { cancel(); return }
        if (result != uri) { fail(localized("A different file was selected. Deletion canceled.", "Выбран другой файл. Удаление отменено.")); return }
        persistDocumentAccess(app.contentResolver, result)
        perform(true)
    }
    private fun finish() {
        step(DeleteStage.Finishing)
        viewModelScope.launch {
            try {
                app.library.forgetDeleted(requireNotNull(saved.get<ArrayList<String>>("aliases")))
                cancel()
            } catch (e: Exception) { fail(localized("File deleted. Could not refresh the library.", "Файл удалён, но не удалось обновить каталог")) }
        }
    }
}

@Composable fun TrackDeletionHost(content: @Composable () -> Unit) {
    val deletion: TrackDeletionModel = viewModel()
    val stage by deletion.stage.collectAsStateWithLifecycle()
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        deletion.systemResult(it.resultCode == Activity.RESULT_OK)
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) deletion.perform(true) else deletion.cancel()
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument(), deletion::picked)
    LaunchedEffect(stage) {
        try {
            when (stage) {
                DeleteStage.Consent -> { deletion.waiting(); consent.launch(IntentSenderRequest.Builder(deletion.sender).build()) }
                DeleteStage.Permission -> { deletion.waiting(); permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) }
                else -> Unit
            }
        } catch (e: Exception) { deletion.fail(localized("Could not open the confirmation dialog", "Не удалось открыть системное подтверждение")) }
    }
    CompositionLocalProvider(LocalDeleteTrack provides deletion::select) { content() }
    when (stage) {
        DeleteStage.Confirm -> AlertDialog(onDismissRequest = deletion::cancel, containerColor = Panel,
            title = { Text(localized("Delete from device?", "Удалить с устройства?")) },
            text = { Text(localized("“${deletion.title}” will be deleted from storage, the queue and playlists. This cannot be undone.", "Файл «${deletion.title}» будет удалён из хранилища, очереди и плейлистов. Это действие нельзя отменить.")) },
            dismissButton = { TextButton(onClick = deletion::cancel) { Text(localized("Cancel", "Отмена")) } },
            confirmButton = { TextButton(onClick = { deletion.perform() }) { Text(localized("Delete file", "Удалить файл"), color = MaterialTheme.colorScheme.error) } })
        DeleteStage.Choose -> AlertDialog(onDismissRequest = deletion::cancel, containerColor = Panel,
            title = { Text(localized("File access", "Доступ к файлу")) },
            text = { Text(localized("Select “${deletion.title}” in the file picker to allow deletion of this file.", "Выберите «${deletion.title}» в проводнике, чтобы разрешить удаление именно этого файла.")) },
            dismissButton = { TextButton(onClick = deletion::cancel) { Text(localized("Cancel", "Отмена")) } },
            confirmButton = { TextButton(onClick = {
                try { deletion.waiting(); picker.launch(arrayOf("*/*")) }
                catch (e: Exception) { deletion.fail(localized("System file picker unavailable", "Системный проводник недоступен")) }
            }) { Text(localized("Select file", "Выбрать файл")) } })
        DeleteStage.Error -> AlertDialog(onDismissRequest = deletion::cancel, containerColor = Panel,
            title = { Text(localized("Delete file", "Удаление файла")) }, text = { Text(deletion.message) },
            confirmButton = { TextButton(onClick = deletion::cancel) { Text(localized("Close", "Закрыть")) } })
        else -> Unit
    }
}
