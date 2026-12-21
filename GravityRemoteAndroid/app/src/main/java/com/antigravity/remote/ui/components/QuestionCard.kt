package com.antigravity.remote.ui.components

import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.antigravity.remote.model.QuestionAnswer
import com.antigravity.remote.model.ToolCallItem
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

typealias QuestionAction = (ToolCallItem, List<QuestionAnswer>, Boolean) -> Unit

private val draftSaver = Saver<List<QuestionAnswer>, String>(
    save = { Json.encodeToString(it) },
    restore = { Json.decodeFromString<List<QuestionAnswer>>(it) }
)

@Composable
internal fun QuestionCard(tool: ToolCallItem, onSubmit: QuestionAction?) {
    val ask = tool.askQuestion ?: return
    val colors = MaterialTheme.colorScheme
    val waiting = ask.status == "waiting"
    val editing = waiting || ask.submitting
    var expanded by rememberSaveable(tool.id) { mutableStateOf(false) }
    var draft by rememberSaveable(tool.id, ask.questions, stateSaver = draftSaver) {
        mutableStateOf(List(ask.questions.size) { QuestionAnswer() })
    }
    val count = draft.count { it.hasAnswer }
    val total = ask.questions.size
    val title = when {
        ask.submitting -> if (ask.status == "cancelled") "正在取消" else "正在提交回答"
        waiting -> "等待你回答"
        ask.status == "cancelled" -> "已取消提问"
        else -> "已回答问题"
    }
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = colors.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) {
                if (ask.submitting) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                else Icon(
                    if (ask.status == "answered") Icons.Rounded.CheckCircle else Icons.AutoMirrored.Rounded.HelpOutline,
                    contentDescription = null, tint = colors.primary
                )
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Text(if (editing) "$count / $total" else "${total} 题", color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.labelLarge)
                if (!editing) IconButton(onClick = { expanded = !expanded }) {
                    Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "收起提问" else "展开提问")
                }
            }
            if (editing || expanded) {
                ask.questions.forEachIndexed { index, entry ->
                    val answer = draft[index]
                    val multi = entry.isMultiSelect
                    val enabled = waiting && onSubmit != null
                    fun update(next: QuestionAnswer) {
                        draft = draft.toMutableList().also { it[index] = next }
                    }
                    var other by rememberSaveable(tool.id, index, entry.question) { mutableStateOf(false) }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(vertical = 10.dp)) {
                        Text("第 ${index + 1} 题 · " + if (multi) "多选" else "单选",
                            color = colors.primary, style = MaterialTheme.typography.labelLarge)
                        Text(entry.question, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                        if (editing) {
                            entry.options.forEach { option ->
                                ChoiceRow(option.text, multi, option.id in answer.selectedOptionIds, enabled) {
                                    if (!multi) other = false
                                    update(answer.toggle(option.id, multi))
                                }
                            }
                            ChoiceRow("其他", multi, other, enabled) {
                                other = !other
                                update(if (multi) answer.copy(writeInResponse = "") else QuestionAnswer())
                            }
                            if (other) OutlinedTextField(
                                value = answer.writeInResponse,
                                onValueChange = { update(answer.copy(writeInResponse = it)) },
                                enabled = enabled,
                                label = { Text("填写其他回答") },
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else if (ask.status == "answered") {
                            val saved = ask.answers.getOrNull(index)
                            val labels = saved?.selectedOptionIds.orEmpty().map { id ->
                                entry.options.firstOrNull { it.id == id }?.text ?: id
                            } + listOfNotNull(saved?.writeInResponse?.takeIf { it.isNotBlank() })
                            Text(if (saved?.skipped == true) "已跳过" else labels.joinToString("、").ifBlank { "无回答记录" },
                                color = colors.primary, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                if (editing && onSubmit != null) {
                    if (count in 1 until total) Text("未作答的题目将跳过", color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall)
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        TextButton(enabled = waiting, onClick = { onSubmit(tool, emptyList(), true) }) { Text("取消提问") }
                        Button(
                            enabled = waiting && count > 0,
                            onClick = { onSubmit(tool, draft, false) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { Text("提交回答") }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChoiceRow(text: String, multi: Boolean, selected: Boolean, enabled: Boolean, choose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val selection = if (multi) Modifier.toggleable(selected, enabled, Role.Checkbox) { choose() }
        else Modifier.selectable(selected, enabled, Role.RadioButton, onClick = choose)
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (selected) colors.secondaryContainer else colors.surfaceContainerLowest,
        contentColor = if (selected) colors.onSecondaryContainer else colors.onSurface
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().then(selection).heightIn(min = 48.dp)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (multi) Checkbox(checked = selected, onCheckedChange = null, enabled = enabled)
            else RadioButton(selected = selected, onClick = null, enabled = enabled)
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
