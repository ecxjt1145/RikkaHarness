package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Add01
import me.rerere.hugeicons.stroke.ArrowLeft01
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.Delete02
import me.rerere.hugeicons.stroke.Folder01
import me.rerere.hugeicons.stroke.Search01
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.skills.SkillCategory
import me.rerere.rikkahub.data.skills.SkillManager
import me.rerere.rikkahub.data.skills.SkillMetadata
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupIcon
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.ui.toast.ToastType
import org.koin.compose.koinInject

/**
 * 用户自定义 Skills 分类的编辑页。
 *
 * 一个分类 = 名字 + 一组技能。分类的总闸（开/关）在扩展管理的分类表头上拨，
 * 这里只管分组和成员。保存后写进 Settings.skillCategories。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SkillCategoryEditorPage(categoryId: String) {
    val settingsStore: SettingsStore = koinInject()
    val skillManager: SkillManager = koinInject()
    val settings by settingsStore.settingsFlow.collectAsStateWithLifecycle()
    val navController = LocalNavController.current
    val toaster = LocalToaster.current
    val scope = rememberCoroutineScope()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var category by remember { mutableStateOf<SkillCategory?>(null) }
    var showPicker by remember { mutableStateOf(false) }

    LaunchedEffect(categoryId, settings) {
        if (category != null) return@LaunchedEffect
        if (settings.init) return@LaunchedEffect
        category = if (categoryId == "new") {
            SkillCategory()
        } else {
            settings.skillCategories.firstOrNull { it.id.toString() == categoryId } ?: SkillCategory()
        }
    }

    val skills by produceState(initialValue = emptyList<SkillMetadata>(), Unit) {
        value = withContext(Dispatchers.IO) {
            runCatching { skillManager.listSkills() }.getOrDefault(emptyList())
        }
    }

    fun update(transform: (SkillCategory) -> SkillCategory) {
        category = category?.let(transform)
    }

    fun save() {
        val current = category ?: return
        val name = current.name.trim()
        if (name.isBlank()) {
            toaster.show("名称不能为空", type = ToastType.Error)
            return
        }
        val duplicate = settings.skillCategories.any {
            it.id != current.id && it.name.equals(name, ignoreCase = true)
        }
        if (duplicate) {
            toaster.show("已经有同名分类了，换个名字", type = ToastType.Error)
            return
        }
        val cleaned = current.copy(name = name)
        scope.launch {
            settingsStore.update { latest ->
                val exists = latest.skillCategories.any { it.id == cleaned.id }
                latest.copy(
                    skillCategories = if (exists) {
                        latest.skillCategories.map { if (it.id == cleaned.id) cleaned else it }
                    } else {
                        latest.skillCategories + cleaned
                    }
                )
            }
            navController.popBackStack()
        }
    }

    fun delete() {
        val current = category ?: return
        scope.launch {
            settingsStore.update { latest ->
                latest.copy(skillCategories = latest.skillCategories.filterNot { it.id == current.id })
            }
            navController.popBackStack()
        }
    }

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = {
                    Text(category?.name?.ifBlank { "未命名分类" } ?: if (categoryId == "new") "添加分类" else "Skills 分类")
                },
                navigationIcon = { BackButton() },
                actions = { TextButton(onClick = ::save, enabled = category != null) { Text("保存") } },
                scrollBehavior = scrollBehavior,
                colors = CustomColors.topBarColors,
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor,
    ) { padding ->
        val current = category
        if (current == null) {
            Text("加载中…", modifier = Modifier.padding(padding).padding(16.dp))
            return@Scaffold
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                CardGroup {
                    formItem(headlineContent = { Text("名称") }) {
                        OutlinedTextField(
                            value = current.name,
                            onValueChange = { value -> update { it.copy(name = value) } },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                        )
                    }
                }
            }
            item {
                CardGroup {
                    item(
                        onClick = { showPicker = true },
                        leadingContent = {
                            CardGroupIcon(
                                icon = HugeIcons.Folder01,
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        },
                        headlineContent = { Text("分类里的技能") },
                        supportingContent = {
                            Text(
                                text = if (current.members.isEmpty()) {
                                    "还没有技能；点这里选择"
                                } else {
                                    "${current.members.size} 个技能"
                                }
                            )
                        },
                        trailingContent = {
                            Icon(HugeIcons.ArrowRight01, contentDescription = "选择技能")
                        },
                    )
                }
            }
            if (categoryId != "new") {
                item {
                    CardGroup {
                        item(
                            onClick = { delete() },
                            leadingContent = {
                                CardGroupIcon(
                                    icon = HugeIcons.Delete02,
                                    containerColor = MaterialTheme.colorScheme.errorContainer,
                                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                )
                            },
                            headlineContent = {
                                Text("删除这个分类", color = MaterialTheme.colorScheme.error)
                            },
                        )
                    }
                }
            }
        }
    }

    if (showPicker) {
        val current = category ?: return
        Dialog(
            onDismissRequest = { showPicker = false },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        ) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                SkillPickerDialog(
                    skills = skills,
                    selected = current.members,
                    onDismiss = { showPicker = false },
                    onConfirm = { members ->
                        update { it.copy(members = members) }
                        showPicker = false
                    },
                )
            }
        }
    }
}

/** 选择分类里包含哪些技能：整行可点的圆角卡片 + 胶囊搜索框。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SkillPickerDialog(
    skills: List<SkillMetadata>,
    selected: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var checked by remember(selected) { mutableStateOf(selected.toSet()) }
    val filtered = remember(skills, query) {
        if (query.isBlank()) skills else skills.filter {
            it.name.contains(query, true) || it.description.contains(query, true)
        }
    }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("选择技能") },
                navigationIcon = {
                    IconButton(onClick = onDismiss) {
                        Icon(HugeIcons.ArrowLeft01, contentDescription = "返回")
                    }
                },
                actions = {
                    TextButton(onClick = { onConfirm(checked.toList()) }) {
                        Text(if (checked.isEmpty()) "确定" else "确定 (${checked.size})")
                    }
                },
                scrollBehavior = scrollBehavior,
                colors = CustomColors.topBarColors,
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor,
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "picker-search") {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("搜索技能") },
                    leadingIcon = { Icon(HugeIcons.Search01, contentDescription = null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(HugeIcons.Cancel01, contentDescription = "清空搜索")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(28.dp),
                )
            }
            item(key = "picker-tools") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (query.isBlank()) "全部技能 · ${filtered.size} 项" else "搜索结果 · ${filtered.size} 项",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    val allSelected = filtered.isNotEmpty() && filtered.all { it.name in checked }
                    TextButton(onClick = {
                        checked = if (allSelected) {
                            checked - filtered.map { it.name }.toSet()
                        } else {
                            checked + filtered.map { it.name }.toSet()
                        }
                    }) {
                        Text(if (allSelected) "取消全选" else "全选")
                    }
                }
            }
            if (filtered.isEmpty()) {
                item(key = "picker-empty") {
                    Text(
                        text = "没有匹配的技能，换个词试试。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                items(filtered, key = { it.name }) { skill ->
                    val isChecked = skill.name in checked
                    Surface(
                        onClick = {
                            checked = if (isChecked) checked - skill.name else checked + skill.name
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp),
                        color = if (isChecked) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        contentColor = if (isChecked) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = isChecked, onCheckedChange = null)
                            Column(
                                modifier = Modifier.weight(1f).padding(start = 8.dp, end = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = skill.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = skill.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isChecked) {
                                        MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
