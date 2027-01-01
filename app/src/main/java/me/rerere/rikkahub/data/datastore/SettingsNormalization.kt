package me.rerere.rikkahub.data.datastore

import me.rerere.rikkahub.data.ai.mcp.McpExposure
import me.rerere.rikkahub.data.model.mcpToolExposureKey
import me.rerere.rikkahub.data.model.withoutLegacyLocalTools
import me.rerere.rikkahub.data.skills.UNCATEGORIZED_SKILL_CATEGORY_ID

/** 读盘后和每次修改后都要过一遍，保证内存里的设置始终是规整的。 */
internal fun Settings.normalized(): Settings =
    withBuiltInDefaults().withoutInvalidReferences().withValuesInRange()

// 补齐缺失的内置提供商/助手/TTS，内置提供商和推荐提供商的描述信息始终以代码里的为准
internal fun Settings.withBuiltInDefaults(): Settings {
    var providers = this.providers.ifEmpty { DEFAULT_PROVIDERS }.toMutableList()
    DEFAULT_PROVIDERS.forEach { defaultProvider ->
        if (providers.none { it.id == defaultProvider.id }) {
            providers.add(defaultProvider.copyProvider())
        }
    }
    providers = providers.map { provider ->
        val defaultProvider = DEFAULT_PROVIDERS.find { it.id == provider.id }
        val recommendedProvider = RECOMMENDED_PROVIDERS.find { it.id == provider.id }
        when {
            defaultProvider != null -> provider.copyProvider(
                builtIn = defaultProvider.builtIn,
                description = defaultProvider.description,
                shortDescription = defaultProvider.shortDescription,
            )

            // 描述不落盘，从推荐列表添加的提供商读盘后按 id 补回
            recommendedProvider != null -> provider.copyProvider(
                description = recommendedProvider.description,
                shortDescription = recommendedProvider.shortDescription,
            )

            else -> provider
        }
    }.toMutableList()
    val assistants = this.assistants.ifEmpty { DEFAULT_ASSISTANTS }.toMutableList()
    DEFAULT_ASSISTANTS.forEach { defaultAssistant ->
        if (assistants.none { it.id == defaultAssistant.id }) {
            assistants.add(defaultAssistant.copy())
        }
    }
    val ttsProviders = this.ttsProviders.ifEmpty { DEFAULT_TTS_PROVIDERS }.toMutableList()
    DEFAULT_TTS_PROVIDERS.forEach { defaultTTSProvider ->
        if (ttsProviders.none { provider -> provider.id == defaultTTSProvider.id }) {
            ttsProviders.add(defaultTTSProvider.copyProvider())
        }
    }
    return copy(
        providers = providers,
        assistants = assistants,
        ttsProviders = ttsProviders,
    )
}

// 去重并清理无效引用
internal fun Settings.withoutInvalidReferences(): Settings {
    val settings = this
    val validMcpServerIds = settings.mcpServers.map { it.id }.toSet()
    val validModeInjectionIds = settings.modeInjections.map { it.id }.toSet()
    val validLorebookIds = settings.lorebooks.map { it.id }.toSet()
    val validQuickMessageIds = settings.quickMessages.map { it.id }.toSet()
    // 大类总闸按分类 id 存；「未分类」也有自己的虚拟 id
    val validSkillCategoryIds = settings.skillCategories.mapTo(HashSet()) { it.id.toString() } +
        UNCATEGORIZED_SKILL_CATEGORY_ID.toString()
    val validModelIds by lazy { settings.providers.flatMap { it.models }.mapTo(HashSet()) { it.id } }
    val asrProviders = settings.asrProviders.distinctBy { it.id }
    return settings.copy(
        providers = settings.providers.distinctBy { it.id }.map { provider ->
            provider.copyProvider(models = provider.models.distinctBy { model -> model.id })
        },
        assistants = settings.assistants.distinctBy { it.id }.map { assistant ->
            // 旧数据迁移：服务器级「隐藏」(hiddenMcpServers) 改成「服务器开关打开 + 该服务器下
            // 没关闭的工具显式隐藏」。之后服务器只剩开/关，三态全在工具自己身上。
            // 迁移后 hiddenMcpServers 清空，下次归一化就是空操作。
            val legacyHiddenServers = assistant.hiddenMcpServers.filter { it in validMcpServerIds }
            val migratedToolExposure = if (legacyHiddenServers.isEmpty()) {
                assistant.mcpToolExposure
            } else {
                assistant.mcpToolExposure.toMutableMap().apply {
                    legacyHiddenServers.forEach { serverId ->
                        val server = settings.mcpServers.firstOrNull { it.id == serverId } ?: return@forEach
                        server.commonOptions.tools.forEach { tool ->
                            val key = mcpToolExposureKey(serverId, tool.name)
                            val current = this[key] ?: tool.exposure
                            if (current != McpExposure.DISABLED) this[key] = McpExposure.HIDDEN
                        }
                    }
                }
            }
            assistant.copy(
                // 过滤掉不存在的 MCP 服务器 ID；旧的隐藏服务器并入开关打开的集合
                mcpServers = (assistant.mcpServers + legacyHiddenServers)
                    .filterTo(LinkedHashSet()) { serverId -> serverId in validMcpServerIds },
                hiddenMcpServers = emptySet(),
                mcpToolExposure = migratedToolExposure,
                // 过滤掉不存在的模式注入 ID
                modeInjectionIds = assistant.modeInjectionIds.filter { id ->
                    id in validModeInjectionIds
                }.toSet(),
                // 过滤掉不存在的 Lorebook ID
                lorebookIds = assistant.lorebookIds.filter { id ->
                    id in validLorebookIds
                }.toSet(),
                // 过滤掉不存在的快捷消息 ID
                quickMessageIds = assistant.quickMessageIds.filter { id ->
                    id in validQuickMessageIds
                }.toSet(),
                // 清掉旧测试版遗留的本地工具占位项
                localTools = assistant.localTools.withoutLegacyLocalTools(),
                hiddenLocalTools = assistant.hiddenLocalTools.withoutLegacyLocalTools(),
                // 过滤掉已经不存在的分类 id
                disabledSkillCategories = assistant.disabledSkillCategories
                    .filterTo(LinkedHashSet()) { it in validSkillCategoryIds },
            )
        },
        // 服务器级三态已取消：旧数据残留的 commonOptions.hidden 清掉（服务器只剩开 / 关）
        mcpServers = settings.mcpServers.map { server ->
            if (server.commonOptions.hidden) {
                server.clone(commonOptions = server.commonOptions.copy(hidden = false))
            } else {
                server
            }
        },
        ttsProviders = settings.ttsProviders.distinctBy { it.id },
        asrProviders = asrProviders,
        selectedASRProviderId = settings.selectedASRProviderId
            ?.takeIf { id -> asrProviders.any { provider -> provider.id == id } }
            ?: asrProviders.firstOrNull()?.id,
        favoriteModels = settings.favoriteModels.filter { it in validModelIds }.distinct(),
        modeInjections = settings.modeInjections.distinctBy { it.id },
        lorebooks = settings.lorebooks.distinctBy { it.id },
        quickMessages = settings.quickMessages.distinctBy { it.id },
    )
}

// 把取值收回合法范围，比如删掉搜索服务后选中的下标可能越界
private fun Settings.withValuesInRange(): Settings = copy(
    searchServiceSelected = searchServiceSelected.coerceIn(0, (searchServices.size - 1).coerceAtLeast(0)),
    defaultTTSPlaybackSpeed = defaultTTSPlaybackSpeed.coerceIn(0.5f, 2.0f),
    autoCompressThreshold = autoCompressThreshold.coerceIn(AUTO_COMPRESS_THRESHOLD_RANGE),
)

/** 自动压缩触发比例的可选范围，设置页的滑块也用它 */
val AUTO_COMPRESS_THRESHOLD_RANGE = 0.5f..0.95f
