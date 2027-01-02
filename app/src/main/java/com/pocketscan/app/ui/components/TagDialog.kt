package com.pocketscan.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.pocketscan.app.data.TagCodec

/**
 * Add and remove the tags on one scan — or on everything that is selected.
 *
 * Tags are typed here rather than picked from a fixed list, because the point of a tag is that
 * the user invents it ("tax", "site visit", a client's name). The tags already in use are
 * offered underneath as one-tap chips, so reusing one is quicker than retyping it and the list
 * does not sprout "Tax", "tax" and "TAX".
 *
 * Nothing is written until Save: the chips are a draft, so a mis-tap is one Cancel away.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TagDialog(
    title: String,
    initialTags: List<String>,
    suggestions: List<String>,
    onDismiss: () -> Unit,
    onSave: (List<String>) -> Unit
) {
    var tags by remember { mutableStateOf(initialTags) }
    var draft by remember { mutableStateOf("") }

    /** Commits whatever is in the field, so a tag typed and not "added" is not lost on Save. */
    fun commitDraft() {
        val next = TagCodec.add(tags, draft)
        tags = next
        draft = ""
    }

    val reuse = suggestions.filter { suggestion -> !TagCodec.contains(tags, suggestion) }
    val atLimit = tags.size >= TagCodec.MAX_TAGS

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                if (tags.isEmpty()) {
                    Text(
                        text = "No tags yet. Type one below — for example “tax”, “March” or a " +
                            "client's name — then tap +.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        tags.forEach { tag ->
                            InputChip(
                                selected = false,
                                onClick = { tags = TagCodec.remove(tags, tag) },
                                label = { Text(tag) },
                                trailingIcon = {
                                    Icon(
                                        Icons.Filled.Close,
                                        contentDescription = "Remove $tag",
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        modifier = Modifier.weight(1f),
                        label = { Text("Add a tag") },
                        singleLine = true,
                        enabled = !atLimit,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { commitDraft() })
                    )
                    Spacer(Modifier.width(4.dp))
                    IconButton(onClick = { commitDraft() }, enabled = draft.isNotBlank() && !atLimit) {
                        Icon(Icons.Filled.Add, contentDescription = "Add tag")
                    }
                }

                if (atLimit) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "That is ${TagCodec.MAX_TAGS} tags — enough for one scan. " +
                            "Remove one to add another.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (reuse.isNotEmpty() && !atLimit) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Tags already in use",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(top = 4.dp)
                    ) {
                        reuse.take(12).forEach { suggestion ->
                            AssistChip(
                                onClick = { tags = TagCodec.add(tags, suggestion) },
                                label = { Text(suggestion) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    // Anything left in the field is saved too — the usual "I typed it, where did
                    // it go?" trap.
                    onSave(TagCodec.parse(TagCodec.join(tags + draft)))
                }
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
