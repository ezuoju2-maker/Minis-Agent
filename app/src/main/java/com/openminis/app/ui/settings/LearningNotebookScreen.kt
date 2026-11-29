package com.openminis.app.ui.settings

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.School
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.openminis.app.R
import com.openminis.app.agent.learning.LessonStore
import com.openminis.app.ui.components.DialogTextField
import com.openminis.app.ui.components.MinisTextButton
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val PAGE_SIZE = 8
private const val TITLE_LIMIT = 110

@Composable
fun LearningNotebookScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val store = remember { LessonStore(context) }
    var lessons by remember { mutableStateOf(store.all()) }
    var query by remember { mutableStateOf("") }
    var pendingDelete by remember { mutableStateOf<LessonStore.Lesson?>(null) }
    var expanded by remember { mutableStateOf(setOf<String>()) }
    var pages by remember { mutableStateOf(0) }

    val dateFmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }

    fun refresh() {
        lessons = store.all()
        pages = 0
    }

    val pending = remember(lessons) {
        lessons.filter { LessonStore.shouldPromote(it.hits, it.promoted) && it.kind != LessonStore.Kind.ERROR }
            .sortedByDescending { it.hits }
    }
    val total = lessons.size
    val promotedCount = lessons.count { it.promoted }
    val lastUpdate = lessons.maxOfOrNull { it.updatedAt }

    val filtered = remember(lessons, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) lessons
        else lessons.filter { lesson ->
            lesson.text.lowercase().contains(q) ||
                lesson.tags.any { it.contains(q) } ||
                lesson.category.id.contains(q) ||
                lesson.kind.id.contains(q)
        }
    }

    SettingsScaffold(title = stringResource(R.string.learning_notebook_title), onBack = onBack) {
        SettingsSection(header = stringResource(R.string.learning_overview_title)) {
            SettingsRow(
                title = stringResource(R.string.learning_stat_total),
                subtitle = stringResource(R.string.learning_stat_total_value, total),
                icon = Icons.Outlined.School,
                showChevron = false,
            )
            SettingsRow(
                title = stringResource(R.string.learning_stat_promoted),
                subtitle = stringResource(R.string.learning_stat_promoted_value, promotedCount),
                showChevron = false,
            )
            SettingsRow(
                title = stringResource(R.string.learning_stat_pending),
                subtitle = stringResource(R.string.learning_stat_pending_value, pending.size),
                showChevron = false,
            )
            SettingsRow(
                title = stringResource(R.string.learning_stat_last),
                subtitle = if (lastUpdate == null) {
                    stringResource(R.string.learning_stat_none)
                } else {
                    dateFmt.format(Date(lastUpdate))
                },
                showChevron = false,
                showDivider = false,
            )
        }

        if (total > 0) {
            DialogTextField(
                value = query,
                onValueChange = { query = it; pages = 0 },
                placeholder = stringResource(R.string.learning_search_placeholder),
                singleLine = true,
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .padding(top = 8.dp),
            )
        }

        if (pending.isNotEmpty()) {
            SettingsSection(
                header = stringResource(R.string.learning_pending_title, pending.size),
                footer = stringResource(R.string.learning_pending_footer),
            ) {
                SettingsRow(
                    title = stringResource(R.string.learning_promote_all),
                    subtitle = stringResource(R.string.learning_promote_all_hint),
                    showChevron = false,
                    trailing = {
                        MinisTextButton(onClick = {
                            pending.forEach { store.promote(it.id) }
                            Toast.makeText(
                                context,
                                context.getString(R.string.learning_promote_all_toast, pending.size),
                                Toast.LENGTH_SHORT,
                            ).show()
                            refresh()
                        }) {
                            Text(stringResource(R.string.learning_promote_action))
                        }
                    },
                )
                pending.take(5).forEachIndexed { index, lesson ->
                    SettingsRow(
                        title = shorten(lesson.text),
                        subtitle = lessonMeta(lesson, dateFmt),
                        showChevron = false,
                        showDivider = index != pending.take(5).lastIndex,
                        trailing = {
                            MinisTextButton(onClick = {
                                store.promote(lesson.id)
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.learning_promoted_toast),
                                    Toast.LENGTH_SHORT,
                                ).show()
                                refresh()
                            }) {
                                Text(stringResource(R.string.learning_promote_action))
                            }
                        },
                    )
                }
            }
        }

        if (total == 0) {
            SettingsSection {
                SettingsRow(
                    title = stringResource(R.string.learning_notebook_empty),
                    subtitle = stringResource(R.string.learning_notebook_empty_hint),
                    showDivider = false,
                    showChevron = false,
                )
            }
        } else if (filtered.isEmpty()) {
            SettingsSection {
                SettingsRow(
                    title = stringResource(R.string.learning_search_empty, query),
                    subtitle = stringResource(R.string.learning_search_empty_hint),
                    icon = Icons.Outlined.Search,
                    showDivider = false,
                    showChevron = false,
                )
            }
        } else {
            for (kind in LessonStore.Kind.values()) {
                val entries = filtered
                    .filter { it.kind == kind }
                    .sortedWith(
                        compareByDescending<LessonStore.Lesson> { it.promoted }
                            .thenByDescending { it.hits }
                            .thenByDescending { it.updatedAt },
                    )
                if (entries.isEmpty() && query.trim().isNotEmpty()) continue
                val visible = entries.take(PAGE_SIZE + pages * PAGE_SIZE)
                SettingsSection(header = kindTitle(kind) + " · " + entries.size) {
                    if (entries.isEmpty()) {
                        SettingsRow(
                            title = stringResource(R.string.learning_notebook_none_in_journal),
                            showDivider = false,
                            showChevron = false,
                        )
                    }
                    visible.forEachIndexed { index, lesson ->
                        val isOpen = lesson.id in expanded
                        SettingsRow(
                            title = shorten(lesson.text),
                            subtitle = buildString {
                                append(lessonMeta(lesson, dateFmt))
                                if (isOpen && lesson.text.length > TITLE_LIMIT) {
                                    append("\n")
                                    append(lesson.text)
                                }
                                if (lesson.tags.isNotEmpty()) {
                                    append("\n#")
                                    append(lesson.tags.joinToString(" #"))
                                }
                            },
                            showChevron = false,
                            showDivider = index != visible.lastIndex,
                            onClick = {
                                expanded = if (isOpen) expanded - lesson.id else expanded + lesson.id
                            },
                            trailing = {
                                IconButton(onClick = { pendingDelete = lesson }) {
                                    Icon(
                                        Icons.Outlined.DeleteOutline,
                                        contentDescription = stringResource(R.string.learning_forget),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            },
                        )
                    }
                    if (entries.size > visible.size) {
                        SettingsRow(
                            title = stringResource(
                                R.string.learning_show_more,
                                minOf(PAGE_SIZE, entries.size - visible.size),
                            ),
                            showChevron = false,
                            showDivider = false,
                            onClick = { pages += 1 },
                        )
                    }
                }
            }
        }

        SettingsSection {
            SettingsRow(
                title = stringResource(R.string.learning_how_it_works),
                subtitle = stringResource(R.string.learning_how_it_works_body),
                showDivider = false,
                showChevron = false,
            )
        }
        Spacer(Modifier.height(24.dp))
    }

    val deleting = pendingDelete
    if (deleting != null) {
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.learning_forget_title)) },
            text = {
                Column {
                    Text(deleting.text)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.learning_forget_message),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                MinisTextButton(onClick = {
                    store.forget(deleting.id)
                    pendingDelete = null
                    refresh()
                }) {
                    Text(stringResource(R.string.learning_forget_confirm))
                }
            },
            dismissButton = {
                MinisTextButton(onClick = { pendingDelete = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}

private fun shorten(text: String): String =
    if (text.length <= TITLE_LIMIT) text else text.take(TITLE_LIMIT).trimEnd() + "…"

@Composable
private fun kindTitle(kind: LessonStore.Kind): String = when (kind) {
    LessonStore.Kind.ERROR -> stringResource(R.string.learning_journal_errors)
    LessonStore.Kind.CORRECTION -> stringResource(R.string.learning_journal_corrections)
    LessonStore.Kind.BEST -> stringResource(R.string.learning_journal_best)
    LessonStore.Kind.GAP -> stringResource(R.string.learning_journal_gaps)
}

@Composable
private fun categoryTitle(category: LessonStore.Category): String = when (category) {
    LessonStore.Category.PREFERENCE -> stringResource(R.string.learning_category_preference)
    LessonStore.Category.WORKFLOW -> stringResource(R.string.learning_category_workflow)
    LessonStore.Category.TECHNICAL -> stringResource(R.string.learning_category_technical)
    LessonStore.Category.IDENTITY -> stringResource(R.string.learning_category_identity)
    LessonStore.Category.PERSONA -> stringResource(R.string.learning_category_persona)
}

@Composable
private fun lessonMeta(lesson: LessonStore.Lesson, dateFmt: SimpleDateFormat): String {
    val category = categoryTitle(lesson.category)
    val state = if (lesson.promoted) {
        stringResource(R.string.learning_state_promoted)
    } else {
        stringResource(R.string.learning_entry_meta, lesson.hits, lesson.uses)
    }
    return "$category · $state · ${dateFmt.format(Date(lesson.updatedAt))}"
}
