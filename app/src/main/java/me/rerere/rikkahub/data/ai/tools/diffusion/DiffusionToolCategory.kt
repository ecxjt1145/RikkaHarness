package me.rerere.rikkahub.data.ai.tools.diffusion

import kotlinx.serialization.Serializable
import me.rerere.rikkahub.data.ai.tools.DiffusionEntry
import kotlin.uuid.Uuid

/**
 * 用户自定义的扩散工具分类（大分类）。
 *
 * 和内置分组（按 kind 分 local / skills，按 server 分 MCP）不同：这里的分类是用户自己
 * 定的，可以横跨 MCP、本地工具和技能，也可以起一个模型看得懂的名字，比如「调研」
 * 「写代码」。每个分类带一段 [catalog] 文字，`diffusion_mode` 的 catalog 结果会把它
 * 原样返回给模型；模型还能按分类名搜索（`{"category": "<name>"}`），或者一次性挂载
 * 整类条目（`{"action": "mount", "category": "<name>"}`）。
 *
 * 成员存的是稳定 ref（[DiffusionEntryRef]），不是显示名：服务器或技能改名都不漂移。
 */
@Serializable
data class DiffusionToolCategory(
    val id: Uuid = Uuid.random(),
    val name: String = "",
    /** 写给模型看的分类说明；diffusion_mode 的 catalog 结果原样返回。 */
    val catalog: String = "",
    /** 分类成员：按 [DiffusionEntryRef.matches] 与扩散条目匹配。 */
    val entries: List<DiffusionEntryRef> = emptyList(),
    val enabled: Boolean = true,
) {
    /** 该条目是不是这个分类的成员。 */
    fun contains(entry: DiffusionEntry): Boolean = entries.any { it.matches(entry.ref) }

    /** 该 ref 是不是这个分类的成员。 */
    fun contains(ref: DiffusionEntryRef): Boolean = entries.any { it.matches(ref) }
}

/** 按名字找分类（忽略大小写）。模型传来的 `category` 走这里。 */
fun List<DiffusionToolCategory>.findByName(name: String): DiffusionToolCategory? =
    firstOrNull { it.name.equals(name, ignoreCase = true) }
