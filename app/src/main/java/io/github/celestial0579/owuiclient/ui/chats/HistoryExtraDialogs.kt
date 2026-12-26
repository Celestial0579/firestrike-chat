// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.chats

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.celestial0579.owuiclient.R
import io.github.celestial0579.owuiclient.data.chat.ExportFormat
import io.github.celestial0579.owuiclient.data.dto.GroupDto
import io.github.celestial0579.owuiclient.data.dto.UserInfoDto
import io.github.celestial0579.owuiclient.data.repository.FolderSettings
import io.github.celestial0579.owuiclient.data.repository.NamedAccess
import io.github.celestial0579.owuiclient.data.repository.NamedGrants
import io.github.celestial0579.owuiclient.data.repository.PrincipalName
import io.github.celestial0579.owuiclient.data.repository.PrincipalType
import io.github.celestial0579.owuiclient.data.repository.ShareMode
import io.github.celestial0579.owuiclient.ui.common.text
import io.github.celestial0579.owuiclient.ui.theme.BrandShapes
import kotlinx.serialization.json.JsonObject

// Dialogs for folder settings, folder sharing, named access and chat export.

/** Named users and groups of an access list, with "write" switches for folders. */
@Composable
internal fun NamedAccessList(
    entries: List<NamedAccess>,
    names: Map<String, PrincipalName>,
    enabled: Boolean,
    showWrite: Boolean,
    onWrite: (PrincipalType, String, Boolean) -> Unit,
    onRemove: (PrincipalType, String) -> Unit,
    onAdd: () -> Unit,
) {
    Text(
        stringResource(R.string.history_access_people),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
    )
    if (entries.isEmpty()) {
        Text(stringResource(R.string.history_access_none), style = MaterialTheme.typography.bodySmall)
    }
    for (entry in entries) {
        val known = names[entry.key]
        val name = when {
            known != null -> known.name
            entry.type == PrincipalType.TEAM -> stringResource(R.string.history_access_team)
            else -> stringResource(R.string.history_access_unknown)
        }
        val kind = stringResource(
            when (entry.type) {
                PrincipalType.USER -> R.string.history_access_kind_user
                PrincipalType.GROUP -> R.string.history_access_kind_group
                PrincipalType.TEAM -> R.string.history_access_kind_team
            },
        )
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(known?.detail ?: kind, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (showWrite) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.toggleable(
                        value = entry.write,
                        enabled = enabled,
                        role = Role.Checkbox,
                        onValueChange = { onWrite(entry.type, entry.id, it) },
                    ),
                ) {
                    Checkbox(checked = entry.write, onCheckedChange = null, enabled = enabled)
                    Text(stringResource(R.string.history_access_write), style = MaterialTheme.typography.bodySmall)
                }
            }
            IconButton(onClick = { onRemove(entry.type, entry.id) }, enabled = enabled) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.history_access_remove, name))
            }
        }
    }
    TextButton(onClick = onAdd, enabled = enabled, shape = BrandShapes.square) {
        Icon(Icons.Filled.Add, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.history_access_add))
    }
}

/** "Clone only" or "Allow replies", like the web app's sharing mode. */
@Composable
internal fun ShareModeOptions(mode: ShareMode, enabled: Boolean, onMode: (ShareMode) -> Unit) {
    Text(
        stringResource(R.string.history_share_mode),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
    )
    VisibilityOption(
        selected = mode == ShareMode.CLONE_ONLY,
        enabled = enabled,
        label = stringResource(R.string.history_share_mode_clone),
        hint = stringResource(R.string.history_share_mode_clone_hint),
        onClick = { onMode(ShareMode.CLONE_ONLY) },
    )
    VisibilityOption(
        selected = mode == ShareMode.ALLOW_REPLIES,
        enabled = enabled,
        label = stringResource(R.string.history_share_mode_replies),
        hint = stringResource(R.string.history_share_mode_replies_hint),
        onClick = { onMode(ShareMode.ALLOW_REPLIES) },
    )
}

@Composable
internal fun FolderShareDialog(
    share: FolderShareState,
    onMode: (ShareMode) -> Unit,
    onWrite: (PrincipalType, String, Boolean) -> Unit,
    onRemove: (PrincipalType, String) -> Unit,
    onAddPeople: () -> Unit,
    onDismiss: () -> Unit,
) {
    val enabled = !share.loading && !share.busy
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.history_folder_share)) },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                Text(
                    share.folder.name.ifBlank { share.folder.id },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.history_folder_share_intro), style = MaterialTheme.typography.bodySmall)
                if (share.folder.parentId != null) {
                    Spacer(Modifier.size(4.dp))
                    Text(stringResource(R.string.history_folder_share_parent), style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.size(12.dp))
                if (share.loading) {
                    ProgressRow()
                } else {
                    NamedAccessList(
                        entries = NamedGrants.entries(share.grants),
                        names = share.names,
                        enabled = enabled,
                        showWrite = true,
                        onWrite = onWrite,
                        onRemove = onRemove,
                        onAdd = onAddPeople,
                    )
                    Spacer(Modifier.size(12.dp))
                    ShareModeOptions(mode = share.mode, enabled = enabled, onMode = onMode)
                }
                if (share.busy && !share.loading) ProgressRow()
                val error = share.error
                if (error != null) {
                    Text(error.text(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss, shape = BrandShapes.square) { Text(stringResource(R.string.history_close)) } },
        shape = BrandShapes.square,
    )
}

/** Users from the server search and groups the user may share with. */
@Composable
internal fun PeoplePickerDialog(
    picker: PeoplePickerState,
    onQuery: (String) -> Unit,
    onUser: (UserInfoDto) -> Unit,
    onGroup: (GroupDto) -> Unit,
    onDismiss: () -> Unit,
) {
    val res = LocalResources.current
    val query = picker.query.trim()
    val groups = if (query.isEmpty()) picker.groups else picker.groups.filter { it.name.contains(query, ignoreCase = true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.history_access_add)) },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = picker.query,
                    onValueChange = onQuery,
                    label = { Text(stringResource(R.string.history_access_search)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = BrandShapes.square,
                )
                Spacer(Modifier.size(8.dp))
                if (groups.isNotEmpty()) {
                    PickerSection(stringResource(R.string.history_access_groups))
                    for (group in groups) {
                        PickerEntry(
                            name = group.name.ifBlank { group.id },
                            detail = group.memberCount?.let { res.getQuantityString(R.plurals.history_access_members, it, it) },
                            onClick = { onGroup(group) },
                        )
                    }
                }
                PickerSection(stringResource(R.string.history_access_users))
                if (picker.loading) {
                    ProgressRow()
                } else if (picker.users.isEmpty()) {
                    Text(stringResource(R.string.history_access_no_users), style = MaterialTheme.typography.bodySmall)
                }
                for (user in picker.users) {
                    PickerEntry(name = user.name.ifBlank { user.id }, detail = user.email, onClick = { onUser(user) })
                }
                val error = picker.error
                if (error != null) {
                    Text(error.text(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss, shape = BrandShapes.square) { Text(stringResource(R.string.action_cancel)) } },
        shape = BrandShapes.square,
    )
}

@Composable
private fun PickerSection(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
    )
}

@Composable
private fun PickerEntry(name: String, detail: String?, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
    ) {
        Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!detail.isNullOrBlank()) {
            Text(detail, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Name, description, system prompt and knowledge of a folder, like the web app's folder modal. */
@Composable
internal fun FolderSettingsDialog(
    edit: FolderSettingsState,
    onSave: (name: String, description: String, systemPrompt: String) -> Unit,
    onRemoveKnowledge: (JsonObject) -> Unit,
    onSearchKnowledge: (String) -> Unit,
    onAddKnowledge: (JsonObject) -> Unit,
    onCloseKnowledge: () -> Unit,
    onDismiss: () -> Unit,
) {
    // The fields start from the server values once they are loaded.
    var name by remember(edit.folder.id, edit.loaded) { mutableStateOf(edit.name.ifEmpty { edit.folder.name }) }
    var description by remember(edit.folder.id, edit.loaded) { mutableStateOf(edit.settings.description) }
    var systemPrompt by remember(edit.folder.id, edit.loaded) { mutableStateOf(edit.settings.systemPrompt) }
    val enabled = edit.loaded && !edit.busy
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.history_folder_settings)) },
        text = {
            Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState())) {
                if (edit.loading) {
                    ProgressRow()
                } else if (edit.loaded) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text(stringResource(R.string.history_folder_name)) },
                        singleLine = true,
                        enabled = enabled,
                        modifier = Modifier.fillMaxWidth(),
                        shape = BrandShapes.square,
                    )
                    Spacer(Modifier.size(8.dp))
                    OutlinedTextField(
                        value = description,
                        onValueChange = { description = it },
                        label = { Text(stringResource(R.string.history_folder_description)) },
                        enabled = enabled,
                        modifier = Modifier.fillMaxWidth(),
                        shape = BrandShapes.square,
                    )
                    Spacer(Modifier.size(8.dp))
                    OutlinedTextField(
                        value = systemPrompt,
                        onValueChange = { systemPrompt = it },
                        label = { Text(stringResource(R.string.history_folder_system_prompt)) },
                        supportingText = { Text(stringResource(R.string.history_folder_system_prompt_hint)) },
                        minLines = 3,
                        enabled = enabled,
                        modifier = Modifier.fillMaxWidth(),
                        shape = BrandShapes.square,
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(
                        stringResource(R.string.history_folder_knowledge),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(stringResource(R.string.history_folder_knowledge_hint), style = MaterialTheme.typography.bodySmall)
                    for (entry in edit.settings.files) {
                        val label = FolderSettings.label(entry)
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            IconButton(onClick = { onRemoveKnowledge(entry) }, enabled = enabled) {
                                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.history_folder_knowledge_remove, label))
                            }
                        }
                    }
                    TextButton(onClick = { onSearchKnowledge("") }, enabled = enabled, shape = BrandShapes.square) {
                        Icon(Icons.Filled.Add, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.history_folder_knowledge_add))
                    }
                }
                if (edit.busy && !edit.loading) ProgressRow()
                val error = edit.error
                if (error != null) {
                    Text(error.text(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(name, description, systemPrompt) },
                enabled = enabled && name.isNotBlank(),
                shape = BrandShapes.square,
            ) { Text(stringResource(R.string.history_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss, shape = BrandShapes.square) { Text(stringResource(R.string.action_cancel)) } },
        shape = BrandShapes.square,
    )

    val results = edit.knowledge
    if (results != null) {
        KnowledgePickerDialog(
            results = results,
            loading = edit.knowledgeLoading,
            onQuery = onSearchKnowledge,
            onPick = onAddKnowledge,
            onDismiss = onCloseKnowledge,
        )
    }
}

@Composable
private fun KnowledgePickerDialog(
    results: List<JsonObject>,
    loading: Boolean,
    onQuery: (String) -> Unit,
    onPick: (JsonObject) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.history_folder_knowledge_add)) },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = query,
                    onValueChange = {
                        query = it
                        onQuery(it)
                    },
                    label = { Text(stringResource(R.string.history_folder_knowledge_search)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = BrandShapes.square,
                )
                Spacer(Modifier.size(8.dp))
                if (loading) {
                    ProgressRow()
                } else if (results.isEmpty()) {
                    Text(stringResource(R.string.history_folder_knowledge_none), style = MaterialTheme.typography.bodySmall)
                }
                for (item in results) {
                    PickerEntry(name = FolderSettings.label(item), detail = null, onClick = { onPick(item) })
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss, shape = BrandShapes.square) { Text(stringResource(R.string.action_cancel)) } },
        shape = BrandShapes.square,
    )
}

/** Export as JSON (importable) or Markdown, saved as a document or sent through the share sheet. */
@Composable
internal fun ExportDialog(
    export: ExportState,
    onExport: (ExportFormat, ExportTarget) -> Unit,
    onDismiss: () -> Unit,
) {
    var format by remember(export.chat.id) { mutableStateOf(ExportFormat.MARKDOWN) }
    val enabled = !export.busy && export.ready == null && export.awaitingDocument == null
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.history_export_title)) },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                Text(
                    export.chat.title?.ifBlank { null } ?: stringResource(R.string.chat_untitled),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.size(8.dp))
                VisibilityOption(
                    selected = format == ExportFormat.MARKDOWN,
                    enabled = enabled,
                    label = stringResource(R.string.history_export_markdown),
                    hint = stringResource(R.string.history_export_markdown_hint),
                    onClick = { format = ExportFormat.MARKDOWN },
                )
                VisibilityOption(
                    selected = format == ExportFormat.JSON,
                    enabled = enabled,
                    label = stringResource(R.string.history_export_json),
                    hint = stringResource(R.string.history_export_json_hint),
                    onClick = { format = ExportFormat.JSON },
                )
                if (export.busy) ProgressRow()
                val error = export.error
                if (error != null) {
                    Text(error.text(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = { onExport(format, ExportTarget.SHARE) }, enabled = enabled, shape = BrandShapes.square) {
                    Text(stringResource(R.string.history_export_share))
                }
                TextButton(onClick = { onExport(format, ExportTarget.SAVE) }, enabled = enabled, shape = BrandShapes.square) {
                    Text(stringResource(R.string.history_export_save))
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, shape = BrandShapes.square) { Text(stringResource(R.string.action_cancel)) } },
        shape = BrandShapes.square,
    )
}
