package studio.pureblack.library

import studio.pureblack.localized

import android.Manifest
import android.app.RecoverableSecurityException
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.DocumentsContract
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

fun persistDocumentAccess(resolver: ContentResolver, uri: Uri) {
    val read = Intent.FLAG_GRANT_READ_URI_PERMISSION
    runCatching { resolver.takePersistableUriPermission(uri, read or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
        .recoverCatching { resolver.takePersistableUriPermission(uri, read) }
}

sealed interface DeleteResult {
    data object Deleted : DeleteResult
    data object ChooseDocument : DeleteResult
    data object LegacyPermission : DeleteResult
    data class Consent(val sender: IntentSender, val systemDeletes: Boolean) : DeleteResult
}

/** Resolve known SAF / MediaStore aliases while the selected document still exists. */
suspend fun deletionAliases(context: Context, uri: Uri, tracks: List<Track>): ArrayList<String> = withContext(Dispatchers.IO) {
    val aliases = arrayListOf(uri.toString())
    if (Build.VERSION.SDK_INT < 29) return@withContext aliases
    fun mediaKey(item: Uri): Pair<String, Long>? = runCatching {
        val media = if (item.authority == MediaStore.AUTHORITY) item else MediaStore.getMediaUri(context, item) ?: return null
        val volume = context.contentResolver.query(media, arrayOf(MediaStore.MediaColumns.VOLUME_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: return null
        volume to (media.lastPathSegment?.toLongOrNull() ?: return null)
    }.getOrNull()
    val key = mediaKey(uri) ?: return@withContext aliases
    for (t in tracks) {
        val other = Uri.parse(t.uri)
        if (other != uri && (t.source == "document" || other.lastPathSegment == key.second.toString()) && mediaKey(other) == key)
            aliases += t.uri
    }
    aliases
}

/** For shared audio on Android 11+, Android itself confirms and performs the deletion. */
suspend fun sharedDeleteConsent(context: Context, uri: Uri): IntentSender? = withContext(Dispatchers.IO) {
    if (Build.VERSION.SDK_INT < 30 || uri.authority != MediaStore.AUTHORITY) return@withContext null
    val resolver = context.contentResolver
    val owner = resolver.query(uri, arrayOf(MediaStore.MediaColumns.OWNER_PACKAGE_NAME), null, null, null)
        ?.use { if (it.moveToFirst()) it.getString(0) else null }
    if (owner == context.packageName) null else MediaStore.createDeleteRequest(resolver, listOf(uri)).intentSender
}

suspend fun deleteAudioFile(context: Context, uri: Uri): DeleteResult = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver
    if (DocumentsContract.isDocumentUri(context, uri)) {
        val flags = resolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_FLAGS), null, null, null)
            ?.use { if (it.moveToFirst()) it.getInt(0) else 0 } ?: 0
        check(flags and DocumentsContract.Document.FLAG_SUPPORTS_DELETE != 0) { localized("The file manager cannot delete this file", "Проводник не поддерживает удаление этого файла") }
        if (context.checkUriPermission(uri, Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_WRITE_URI_PERMISSION) != PackageManager.PERMISSION_GRANTED)
            return@withContext DeleteResult.ChooseDocument
        check(DocumentsContract.deleteDocument(resolver, uri)) { localized("The file manager did not delete the file", "Проводник не удалил файл") }
        return@withContext DeleteResult.Deleted
    }
    require(uri.authority == MediaStore.AUTHORITY) { localized("The provider cannot delete this file", "Провайдер не поддерживает удаление этого файла") }
    if (Build.VERSION.SDK_INT == 28 && context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED)
        return@withContext DeleteResult.LegacyPermission
    try {
        check(resolver.delete(uri, null, null) == 1) { localized("File missing or already deleted", "Файл не найден или уже удалён") }
        DeleteResult.Deleted
    } catch (e: SecurityException) {
        when {
            Build.VERSION.SDK_INT >= 30 -> DeleteResult.Consent(MediaStore.createDeleteRequest(resolver, listOf(uri)).intentSender, true)
            Build.VERSION.SDK_INT == 29 && e is RecoverableSecurityException -> DeleteResult.Consent(e.userAction.actionIntent.intentSender, false)
            else -> throw e
        }
    }
}
