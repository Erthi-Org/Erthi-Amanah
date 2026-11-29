package com.erthi.amanah.ui.screens.will

import androidx.activity.compose.BackHandler
import com.erthi.amanah.ui.components.OrnamentalIcon
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.erthi.amanah.R
import com.erthi.amanah.data.db.entity.WillEntity
import com.erthi.amanah.ui.components.ErthiTopBar
import com.erthi.amanah.ui.theme.*
import com.erthi.amanah.ui.viewmodel.WillViewModel
import kotlinx.coroutines.CancellationException

@Composable
fun WillEditorScreen(
    onBack: () -> Unit,
    willId: Long? = null,
    viewModel: WillViewModel = hiltViewModel(),
) {
    var title by remember { mutableStateOf("") }
    var content by remember { mutableStateOf("") }
    var original by remember { mutableStateOf<WillEntity?>(null) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    var showLegalDialog by remember { mutableStateOf(false) }
    val defaultTitle = stringResource(R.string.app_name)
    val canEdit = willId == null || original != null

    LaunchedEffect(willId) {
        if (willId != null) {
            try {
                val stored = viewModel.openForEditing(willId)
                title = stored.title
                content = stored.content
                original = stored
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = true
            }
        }
    }

    BackHandler(enabled = saving) {}
    fun save(isDraft: Boolean) {
        if (saving || !canEdit) return
        saving = true
        error = false
        viewModel.saveWill(
            original, title.ifBlank { defaultTitle }, content, isDraft,
            onSaved = onBack,
            onFailure = { saving = false; error = true },
        )
    }

    if (showLegalDialog) {
        AlertDialog(
            onDismissRequest = { showLegalDialog = false },
            containerColor = NavyCard,
            title = { Text(stringResource(R.string.will_legal_title), color = TextPrimary) },
            text = {
                Text(
                    stringResource(R.string.will_legal_notice),
                    color = TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showLegalDialog = false
                    save(isDraft = false)
                }) { Text(stringResource(R.string.will_confirm_save), color = SilverBlue) }
            },
            dismissButton = {
                TextButton(onClick = { showLegalDialog = false }) {
                    Text(stringResource(R.string.btn_cancel), color = TextSecondary)
                }
            },
        )
    }

    Scaffold(
        topBar = {
            ErthiTopBar(
                title = stringResource(if (willId == null) R.string.will_write else R.string.will_edit),
                onBack = { if (!saving) onBack() },
                actions = {
                    IconButton(enabled = canEdit && !saving, onClick = { save(isDraft = true) }) {
                        OrnamentalIcon(
                            Icons.Default.Save,
                            contentDescription = stringResource(R.string.will_save_draft),
                            tint = SilverBlue,
                        )
                    }
                },
            )
        },
        containerColor = NavyDeep,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .padding(16.dp),
        ) {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text(stringResource(R.string.will_title_field), color = TextSecondary) },
                modifier = Modifier.fillMaxWidth().testTag("will-title"),
                colors = erthiFieldColors(),
                enabled = canEdit && !saving,
                singleLine = true,
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = content,
                onValueChange = { content = it },
                label = { Text(stringResource(R.string.will_body_field), color = TextSecondary) },
                modifier = Modifier.fillMaxWidth().weight(1f).testTag("will-body"),
                colors = erthiFieldColors(),
                enabled = canEdit && !saving,
                maxLines = Int.MAX_VALUE,
            )
            Spacer(Modifier.height(12.dp))
            if (error) Text(stringResource(R.string.will_save_error), color = EmergencyRed)
            Text(
                stringResource(R.string.will_encrypted_body),
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted,
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { showLegalDialog = true },
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(26.dp),
                colors = ButtonDefaults.buttonColors(containerColor = SilverBlue, contentColor = NavyDeep),
                enabled = canEdit && !saving && content.isNotBlank(),
            ) {
                Text(stringResource(R.string.will_save_final), fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun erthiFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = SilverBlue, unfocusedBorderColor = DividerColor,
    focusedLabelColor = SilverBlue, cursorColor = SilverBlue,
    focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary,
)
