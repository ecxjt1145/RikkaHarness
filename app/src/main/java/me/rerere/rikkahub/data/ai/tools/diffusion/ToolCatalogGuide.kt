package me.rerere.rikkahub.data.ai.tools.diffusion

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import me.rerere.rikkahub.data.ai.tools.DiffusionEntry

/**
 * 目录引导的详细程度。
 *
 * 引导放在**工具定义**里而不是系统提示词里，理由有两个：
 *
 * 1. 工具定义本来就在请求前缀最前面，改挂载状态已经在动它，加不加这段不影响缓存命运
 * 2. 系统提示词参与 persona 锚定，往里塞功能说明会重新锚定，用户改人格设定时容易打架
 *
 * 三种强度的区别只在「说多少」，都要遵守同一条禁令：**不出现任何别家工具名**。
 * 名字是锚点，模型会跳过检索直接扑向被点到的那个。
 */
@Serializable
enum class DiffusionGuideStyle {
    /** 只说存在。上下文极紧张时用，代价是模型经常不知道还能查。 */
    @SerialName("minimal")
    MINIMAL,

    /** 存在 + 契约 + 形状。默认。 */
    @SerialName("standard")
    STANDARD,

    /** 再加「加载之后怎么用」。模型反复把加载调用当执行调用时，用这档纠正。 */
    @SerialName("detailed")
    DETAILED,
}

/** 存盘用的名字，与 [SerialName] 一致；改名等于改存档格式，必须显式改这里。 */
internal fun DiffusionGuideStyle.serialName(): String = when (this) {
    DiffusionGuideStyle.MINIMAL -> "minimal"
    DiffusionGuideStyle.STANDARD -> "standard"
    DiffusionGuideStyle.DETAILED -> "detailed"
}

/** 认不出的值退回默认档。 */
internal fun diffusionGuideStyleOf(value: String): DiffusionGuideStyle =
    DiffusionGuideStyle.entries.firstOrNull {
        it.serialName().equals(value, ignoreCase = true)
    } ?: DiffusionGuideStyle.STANDARD

/**
 * 生成放进工具描述开头的那段引导。
 *
 * [categories] 是目录里的分类数量，只给数量不给分类名——给了名字就等于给了锚点。
 */
fun diffusionGuideText(
    style: DiffusionGuideStyle,
    categories: Int,
): String {
    if (categories <= 0) return ""
    return buildString {
        when (style) {
            DiffusionGuideStyle.MINIMAL -> {
                append("Some tools are registered but not loaded. ")
                append("This tool is their catalogue: use it to find and load what you need.")
            }

            DiffusionGuideStyle.STANDARD -> {
                append("Some tools and skills are registered but are not in your tool list right now. ")
                append("This tool is their catalogue: search it to see what exists, then load what you need. ")
                append("Loading applies to this conversation only, ")
                append("does not change the working directory or permissions, and can be undone. ")
                append("It is organised by function and currently holds ")
                append(categories)
                append(if (categories == 1) " category. " else " categories. ")
                append("When the tools you already have cannot cover what you are trying to do, ")
                append("check the catalogue before working around the gap.")
            }

            DiffusionGuideStyle.DETAILED -> {
                append("Some tools and skills are registered but are not in your tool list right now. ")
                append("This tool is their catalogue: search it to see what exists, then load what you need. ")
                append("Loading applies to this conversation only, ")
                append("does not change the working directory or permissions, and can be undone. ")
                append("It is organised by function and currently holds ")
                append(categories)
                append(if (categories == 1) " category. " else " categories. ")
                append("\n\n")
                append("A loaded entry joins your tool list from the next step with its own schema; ")
                append("call it directly rather than through this tool. ")
                append("Every action returns a report that says what changed, what is loaded now, ")
                append("and what to do next — read it before retrying.")
            }
        }
    }
}

/** 分类数量。MCP 按服务器粗分，其余按类型。 */
fun diffusionCategoryCount(entries: List<DiffusionEntry>): Int =
    entries.mapTo(LinkedHashSet()) { entry ->
        when (entry.kind) {
            "mcp" -> entry.server?.takeIf { it.isNotBlank() } ?: "mcp"
            else -> entry.kind
        }
    }.size
