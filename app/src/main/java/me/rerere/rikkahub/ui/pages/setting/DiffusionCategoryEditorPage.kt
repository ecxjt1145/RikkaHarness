package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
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
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.Delete02
import me.rerere.hugeicons.stroke.Folder01
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionToolCategory
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.skills.SkillManager
import me.rerere.rikkahub.data.skills.SkillMetadata
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupIcon
import me.rerere.rikkahub.ui.components.ui.switchItem
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.ui.toast.ToastType
import org.koin.compose.koinInject

/**
 * 自定义扩散分类（大分类）的编辑页。
 *
 * 一个分类 = 名字 + 一段给模型看的 catalog + 一组条目 + 启用开关。
 * 保存后写进 Settings.diffusionToolCategories，`diffusion_mode` 的 catalog 结果里
 * 会带上这个名字和 catalog；模型按分类名搜索或 `{"action": "mount", "category": ...}`
 * 时，成员按这里选的条目展开。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiffusionCategoryEditorPage(categoryId: String) {
    val settingsStore: SettingsStore = koinInject()
    val skillManager: SkillManager = koinInject()
    val settings by settingsStore.settingsFlow.collectAsStateWithLifecycle()
    val navController = LocalNavController.current
    val toaster = LocalToaster.current
    val scope = rememberCoroutineScope()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var category by remember { mutableStateOf<DiffusionToolCategory?>(null) }
    var showPicker by remember { mutableStateOf(false) }

    LaunchedEffect(categoryId, settings) {
        if (category != null) return@LaunchedEffect
        if (settings.init) return@LaunchedEffect
        category = if (categoryId == "new") {
            DiffusionToolCategory()
        } else {
            settings.diffusionToolCategories.firstOrNull { it.id.toString() == categoryId }
                ?: DiffusionToolCategory()
        }
    }

    val skills by produceState(initialValue = emptyList<SkillMetadata>(), Unit) {
        value = withContext(Dispatchers.IO) {
            runCatching { skillManager.listSkills() }.getOrDefault(emptyList())
        }
    }
    val refGroups = remember(settings.mcpServers, skills) { buildDiffusionRefGroups(settings, skills) }

    fun update(transform: (DiffusionToolCategory) -> DiffusionToolCategory) {
        category = category?.let(transform)
    }

    fun save() {
        val current = category ?: return
        val name = current.name.trim()
        if (name.isBlank()) {
            toaster.show("名称不能为空", type = ToastType.Error)
            return
        }
        val duplicate = settings.diffusionToolCategories.any {
            it.id != current.id && it.name.equals(name, ignoreCase = true)
        }
        if (duplicate) {
            toaster.show("已经有同名分类了，换个名字", type = ToastType.Error)
            return
        }
        val cleaned = current.copy(name = name, catalog = current.catalog.trim())
        scope.launch {
            settingsStore.update { latest ->
                val exists = latest.diffusionToolCategories.any { it.id == cleaned.id }
                latest.copy(
                    diffusionToolCategories = if (exists) {
                        latest.diffusionToolCategories.map { if (it.id == cleaned.id) cleaned else it }
                    } else {
                        latest.diffusionToolCategories + cleaned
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
                latest.copy(
                    diffusionToolCategories = latest.diffusionToolCategories.filterNot { it.id == current.id }
                )
            }
            navController.popBackStack()
        }
    }

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = {
                    Text(category?.name?.ifBlank { "未命名分类" } ?: if (categoryId == "new") "新建分类" else "扩散分类")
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
                    formItem(
                        headlineContent = { Text("catalog") },
                        supportingContent = { Text("模型在 diffusion_mode 的 catalog 结果里看到的就是这段话") },
                    ) {
                        OutlinedTextField(
                            value = current.catalog,
                            onValueChange = { value -> update { it.copy(catalog = value) } },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 2,
                            maxLines = 6,
                        )
                    }
                    switchItem(
                        checked = current.enabled,
                        onCheckedChange = { enabled -> update { it.copy(enabled = enabled) } },
                        headlineContent = { Text("启用") },
                        supportingContent = { Text("停用后模型看不到这个分类，它的成员也不受影响") },
                    )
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
                        headlineContent = { Text("分类里的条目") },
                        supportingContent = {
                            Text(
                                text = if (current.entries.isEmpty()) {
                                    "还没有条目；点这里选择工具或技能"
                                } else {
                                    "${current.entries.size} 个条目"
                                }
                            )
                        },
                        trailingContent = {
                            Icon(HugeIcons.ArrowRight01, contentDescription = "选择条目")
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
                DiffusionEntryPickerPage(
                    groups = refGroups,
                    selected = current.entries,
                    title = "选择分类里的条目",
                    onBack = { showPicker = false },
                    onConfirm = { entries ->
                        update { it.copy(entries = entries) }
                        showPicker = false
                    },
                )
            }
        }
    }
}
