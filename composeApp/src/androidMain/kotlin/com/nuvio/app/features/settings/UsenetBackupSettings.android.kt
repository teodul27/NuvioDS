package com.nuvio.app.features.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.usenet.UsenetBackup
import com.nuvio.app.features.usenet.UsenetBackupCodec
import com.nuvio.app.features.usenet.UsenetBackupRollbackException
import com.nuvio.app.features.usenet.UsenetRepository
import com.nuvio.app.features.usenet.UsenetUiState
import com.nuvio.app.features.profiles.NuvioProfile
import com.nuvio.app.features.profiles.PinEntryDialog
import com.nuvio.app.features.profiles.ProfileRepository
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

private enum class BackupAction { EXPORT, IMPORT }

@Composable
internal actual fun UsenetBackupSettings(isTablet: Boolean, enabled: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var action by remember { mutableStateOf<BackupAction?>(null) }
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var passwordError by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var pendingFile by remember { mutableStateOf<Uri?>(null) }
    var pendingState by remember { mutableStateOf<UsenetUiState?>(null) }
    var pendingRevision by remember { mutableStateOf<Long?>(null) }
    var pendingProfile by remember { mutableStateOf<NuvioProfile?>(null) }
    var selectingProfile by remember { mutableStateOf(false) }
    var pinProfile by remember { mutableStateOf<NuvioProfile?>(null) }
    var pendingEncrypted by remember { mutableStateOf<ByteArray?>(null) }
    val profiles by ProfileRepository.state.collectAsStateWithLifecycle()
    val exported = stringResource(Res.string.usenet_backup_exported)
    val imported = stringResource(Res.string.usenet_backup_imported)
    val exportFailed = stringResource(Res.string.usenet_backup_export_failed)
    val decryptFailed = stringResource(Res.string.usenet_backup_decrypt_failed)
    val restoreFailed = stringResource(Res.string.usenet_backup_restore_failed)
    val rollbackFailed = stringResource(Res.string.usenet_backup_rollback_failed)
    val interrupted = stringResource(Res.string.usenet_backup_interrupted)

    fun clearDialog() {
        action = null
        password = ""
        confirmation = ""
        passwordError = false
    }

    val saveFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val encrypted = pendingEncrypted
        pendingEncrypted = null
        if (uri == null) {
            busy = false
            status = interrupted
        } else if (encrypted == null) {
            status = interrupted
        } else {
            busy = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { it.write(encrypted) }
                    }
                    status = exported
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    status = exportFailed
                } finally {
                    busy = false
                }
            }
        }
    }
    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && (pendingState == null || pendingRevision == null)) {
            pendingProfile = null
            status = interrupted
        } else if (uri != null) {
            pendingFile = uri
            action = BackupAction.IMPORT
        } else {
            pendingState = null
            pendingRevision = null
            pendingProfile = null
            busy = false
            status = interrupted
        }
    }

    SettingsSection(title = stringResource(Res.string.usenet_backup_title), isTablet = isTablet) {
        SettingsGroup(isTablet = isTablet) {
            SettingsNavigationRow(
                title = stringResource(Res.string.usenet_backup_export),
                description = stringResource(Res.string.usenet_backup_export_description),
                enabled = enabled && !busy,
                isTablet = isTablet,
                onClick = { action = BackupAction.EXPORT },
            )
            SettingsGroupDivider(isTablet = isTablet)
            SettingsNavigationRow(
                title = stringResource(Res.string.usenet_backup_import),
                description = stringResource(Res.string.usenet_backup_import_description),
                enabled = enabled && !busy,
                isTablet = isTablet,
                onClick = {
                    pendingState = UsenetRepository.uiState.value
                    pendingRevision = UsenetRepository.backupRevision
                    if (profiles.profiles.isEmpty()) {
                        pendingProfile = null
                        openFile.launch(arrayOf("*/*"))
                    } else {
                        selectingProfile = true
                    }
                },
            )
        }
    }

    if (selectingProfile) {
        AlertDialog(
            onDismissRequest = { selectingProfile = false; pendingState = null; pendingRevision = null },
            title = { Text(stringResource(Res.string.usenet_backup_choose_profile)) },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    profiles.profiles.forEach { profile ->
                        TextButton(onClick = {
                            selectingProfile = false
                            pendingProfile = profile
                            if (profile.pinEnabled && profile.profileIndex != ProfileRepository.activeProfileId) {
                                pinProfile = profile
                            } else {
                                openFile.launch(arrayOf("*/*"))
                            }
                        }) { Text(profile.name) }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { selectingProfile = false; pendingState = null; pendingRevision = null }) { Text(stringResource(Res.string.usenet_cancel)) } },
        )
    }

    pinProfile?.let { profile ->
        PinEntryDialog(
            profileName = profile.name,
            onVerify = { pin -> ProfileRepository.verifyPin(profile.profileIndex, pin) },
            onDismiss = { pinProfile = null; pendingProfile = null; pendingState = null; pendingRevision = null },
            onVerified = {
                pinProfile = null
                openFile.launch(arrayOf("*/*"))
            },
        )
    }

    val currentAction = action
    if (currentAction != null) {
        AlertDialog(
            onDismissRequest = {
                clearDialog()
                pendingFile = null
                pendingState = null
                pendingRevision = null
                pendingProfile = null
            },
            title = { Text(stringResource(if (currentAction == BackupAction.EXPORT) Res.string.usenet_backup_export else Res.string.usenet_backup_import)) },
            text = {
                Column {
                    Text(stringResource(if (currentAction == BackupAction.EXPORT) Res.string.usenet_backup_export_prompt else Res.string.usenet_backup_import_prompt))
                    if (currentAction == BackupAction.IMPORT && pendingProfile != null) {
                        Text(stringResource(Res.string.usenet_backup_profile, pendingProfile!!.name), modifier = Modifier.padding(top = 8.dp))
                    }
                    SettingsSecretTextField(
                        value = password,
                        onValueChange = { password = it; passwordError = false },
                        label = stringResource(Res.string.usenet_backup_password),
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                        isError = passwordError,
                    )
                    if (currentAction == BackupAction.EXPORT) {
                        SettingsSecretTextField(
                            value = confirmation,
                            onValueChange = { confirmation = it; passwordError = false },
                            label = stringResource(Res.string.usenet_backup_confirm_password),
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            isError = passwordError,
                        )
                    }
                    if (passwordError) Text(stringResource(Res.string.usenet_backup_password_invalid))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (currentAction == BackupAction.EXPORT &&
                        (password.length < UsenetBackupCodec.MIN_PASSWORD_LENGTH || password != confirmation)
                    ) {
                        passwordError = true
                    } else {
                        val chars = password.toCharArray()
                        val file = pendingFile
                        val expected = pendingState
                        val revision = pendingRevision
                        val target = pendingProfile
                        val snapshot = UsenetRepository.uiState.value
                        clearDialog()
                        pendingFile = null
                        pendingState = null
                        pendingRevision = null
                        pendingProfile = null
                        busy = true
                        scope.launch {
                            try {
                                if (currentAction == BackupAction.EXPORT) {
                                    check(snapshot.loaded && !snapshot.error)
                                    val encrypted = withContext(Dispatchers.IO) {
                                        UsenetBackupCodec.encrypt(UsenetBackup(snapshot.sources, snapshot.engine), chars)
                                    }
                                    pendingEncrypted = encrypted
                                    saveFile.launch("nuvio-usenet-backup.nuvio")
                                } else {
                                    val backup = try {
                                        withContext(Dispatchers.IO) {
                                            val bytes = requireNotNull(context.contentResolver.openInputStream(requireNotNull(file))).use { input ->
                                                val output = ByteArrayOutputStream()
                                                val buffer = ByteArray(8192)
                                                while (true) {
                                                    val count = input.read(buffer)
                                                    if (count < 0) break
                                                    require(output.size() + count <= UsenetBackupCodec.MAX_BYTES)
                                                    output.write(buffer, 0, count)
                                                }
                                                output.toByteArray()
                                            }
                                            UsenetBackupCodec.decrypt(bytes, chars)
                                        }
                                    } catch (error: CancellationException) {
                                        throw error
                                    } catch (_: Exception) {
                                        status = decryptFailed
                                        return@launch
                                    }
                                    val result = UsenetRepository.restoreBackup(requireNotNull(expected), requireNotNull(revision), target, backup.sources, backup.engine)
                                    status = when {
                                        result.isSuccess -> imported
                                        result.exceptionOrNull() is UsenetBackupRollbackException -> rollbackFailed
                                        else -> restoreFailed
                                    }
                                }
                            } catch (error: CancellationException) {
                                throw error
                            } catch (_: Exception) {
                                status = if (currentAction == BackupAction.EXPORT) exportFailed else restoreFailed
                            } finally {
                                chars.fill('\u0000')
                                busy = false
                            }
                        }
                    }
                }) {
                    Text(stringResource(if (currentAction == BackupAction.EXPORT) Res.string.usenet_backup_export else Res.string.usenet_backup_import))
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    clearDialog()
                    pendingFile = null
                    pendingState = null
                    pendingRevision = null
                    pendingProfile = null
                }) { Text(stringResource(Res.string.usenet_cancel)) }
            },
        )
    }
    status?.let { message ->
        AlertDialog(
            onDismissRequest = { status = null },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { status = null }) { Text(stringResource(Res.string.usenet_cancel)) } },
        )
    }
}
