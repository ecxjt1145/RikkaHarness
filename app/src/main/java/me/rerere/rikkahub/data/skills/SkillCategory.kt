package me.rerere.rikkahub.data.skills

import kotlinx.serialization.Serializable
import me.rerere.rikkahub.data.ai.mcp.McpExposure
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.SkillExposure
import me.rerere.rikkahub.data.model.skillExposure
import kotlin.uuid.Uuid

/** 没归入任何分类的技能统一落到这个分组。 */
const val UNCATEGORIZED_SKILL_CATEGORY = "未分类"

/** 「未分类」虚拟大类的 id：它也能被整体暂停（总闸存在助手上）。 */
val UNCATEGORIZED_SKILL_CATEGORY_ID: Uuid = Uuid.parse("6f0d6d1e-3a1e-4f6e-9d5b-2b6a0f5c9e10")

/**
 * 用户自定义的技能分类（大类）。
 *
 * 成员存技能名（[SkillMetadata.name]）；一个技能可以出现在多个分类里。
 * 分类本身没有三态，只有挂在助手上的一个总闸（[Assistant.withSkillCategoryEnabled]）：
 * 关掉 = 整个大类暂停，成员各自的三态原样保留，再打开就恢复。
 */
@Serializable
data class SkillCategory(
    val id: Uuid = Uuid.random(),
    val name: String = "",
    val members: List<String> = emptyList(),
) {
    fun contains(skillName: String): Boolean = skillName in members
}

/** 界面上的一个分组：一个用户分类（带 id），或「未分类」（[UNCATEGORIZED_SKILL_CATEGORY_ID]）。 */
data class SkillCategoryGroup(
    val id: Uuid,
    val name: String,
    val skills: List<SkillMetadata>,
) {
    val uncategorized: Boolean get() = name == UNCATEGORIZED_SKILL_CATEGORY
}

/**
 * 按用户分类分组：分类按用户建列表的顺序；「未分类」放最后（只列出没被任何分类收进去的技能）。
 */
fun groupSkillsByCategory(
    skills: List<SkillMetadata>,
    categories: List<SkillCategory>,
): List<SkillCategoryGroup> {
    val byName = skills.associateBy { it.name }
    val claimed = HashSet<String>()
    val groups = categories.mapNotNull { category ->
        val members = category.members.mapNotNull { byName[it] }
        if (members.isEmpty()) return@mapNotNull null
        claimed += members.map { it.name }
        SkillCategoryGroup(
            id = category.id,
            name = category.name.ifBlank { "未命名分类" },
            skills = members.sortedBy { it.name },
        )
    }
    val rest = skills.filter { it.name !in claimed }.sortedBy { it.name }
    return if (rest.isEmpty()) {
        groups
    } else {
        groups + SkillCategoryGroup(UNCATEGORIZED_SKILL_CATEGORY_ID, UNCATEGORIZED_SKILL_CATEGORY, rest)
    }
}

/** 大类总闸：默认打开。 */
fun Assistant.isSkillCategoryEnabled(categoryId: Uuid): Boolean =
    categoryId.toString() !in disabledSkillCategories

/** 拨动大类总闸。关掉只暂停整个大类，不改成员各自的三态。 */
fun Assistant.withSkillCategoryEnabled(categoryId: Uuid, enabled: Boolean): Assistant = copy(
    disabledSkillCategories = if (enabled) {
        disabledSkillCategories - categoryId.toString()
    } else {
        disabledSkillCategories + categoryId.toString()
    },
)

/**
 * 技能是否被大类暂停：它所属的分类全部被关掉（不在任何分类里就看「未分类」的总闸）。
 * 一个技能同时在多个分类里时，只要还有一个分类开着就不算暂停。
 */
fun Assistant.isSkillPaused(skillName: String, categories: List<SkillCategory>): Boolean {
    val memberships = categories.filter { it.contains(skillName) }
    return if (memberships.isEmpty()) {
        !isSkillCategoryEnabled(UNCATEGORIZED_SKILL_CATEGORY_ID)
    } else {
        memberships.none { isSkillCategoryEnabled(it.id) }
    }
}

fun McpExposure.asSkillExposure(): SkillExposure = when (this) {
    McpExposure.EXPOSED -> SkillExposure.EXPOSED
    McpExposure.HIDDEN -> SkillExposure.HIDDEN
    McpExposure.DISABLED -> SkillExposure.DISABLED
}

/**
 * 技能运行期生效的三态：大类被暂停时按关闭处理（成员自己存的三态原样不动，重新打开大类就恢复）；
 * 没被暂停就是技能自己的三态。
 */
fun Assistant.effectiveSkillExposure(name: String, categories: List<SkillCategory>): SkillExposure =
    if (isSkillPaused(name, categories)) SkillExposure.DISABLED else skillExposure(name)

/** 当前对 AI 打开（EXPOSED）的技能名：排除被大类暂停的。 */
fun Assistant.effectiveExposedSkillNames(categories: List<SkillCategory>): Set<String> =
    enabledSkills.filterTo(LinkedHashSet()) { !isSkillPaused(it, categories) }
