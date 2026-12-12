package me.rerere.rikkahub.ui.components.tools

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import me.rerere.rikkahub.data.ai.tools.local.LocalToolOption
import kotlin.uuid.Uuid

/**
 * 一次工具多选的结果。
 *
 * 和 [me.rerere.rikkahub.data.anonymous.AnonymousToolPreset] 的三组字段对应，
 * 但故意不直接用它：这个状态在「还没保存」的时候也要能整体比较、整体回滚。
 */
data class ToolSelection(
    val localTools: List<LocalToolOption> = emptyList(),
    val mcpServers: Set<Uuid> = emptySet(),
    val skills: Set<String> = emptySet(),
)

/**
 * 工具多选的可变状态。
 *
 * 这是个普通类，可以 new、可以持有、可以单元测试——[rememberToolSelectionState] 只是
 * 帮你把它绑到组合生命周期上。之所以不再用一堆散落的 `var xxx by remember`：
 * 那些状态没法离开 Composable，改一次要动三个页面，也没法比较「有没有改动」。
 *
 * [isDirty] 拿的是和构造时的那一份比，所以在弹窗里可以直接用来决定「保存」是否可点。
 */
class ToolSelectionState(initial: ToolSelection) {
    private val start = initial

    var localTools by mutableStateOf(initial.localTools)
        private set

    var mcpServers by mutableStateOf(initial.mcpServers)
        private set

    var skills by mutableStateOf(initial.skills)
        private set

    val current: ToolSelection
        get() = ToolSelection(localTools, mcpServers, skills)

    /** 和 [baseline] 比；保存之后 [markClean] 会把它推到现在。 */
    val isDirty: Boolean
        get() = current != baseline

    var baseline by mutableStateOf(start)
        private set

    fun toggleLocal(option: LocalToolOption, checked: Boolean) {
        localTools = if (checked) {
            if (option in localTools) localTools else localTools + option
        } else {
            localTools - option
        }
    }

    fun toggleServer(id: Uuid, checked: Boolean) {
        mcpServers = if (checked) mcpServers + id else mcpServers - id
    }

    fun toggleSkill(name: String, checked: Boolean) {
        skills = if (checked) skills + name else skills - name
    }

    /** 回到构造时的取值；弹窗的「取消」走这里。 */
    fun reset() {
        localTools = start.localTools
        mcpServers = start.mcpServers
        skills = start.skills
    }

    /** 保留当前选择，把基线推到现在——「保存」之后调用，再次打开时 isDirty 才是 false。 */
    fun markClean() {
        baseline = current
    }
}

@Composable
fun rememberToolSelectionState(initial: ToolSelection): ToolSelectionState =
    remember(initial) { ToolSelectionState(initial) }
