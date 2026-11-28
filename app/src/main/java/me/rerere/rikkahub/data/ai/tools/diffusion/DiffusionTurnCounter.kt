package me.rerere.rikkahub.data.ai.tools.diffusion

import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.bindConfig

/**
 * 只给用户真实发起的回合计数。
 * 匿名子代理和通知轮不调用这个函数，因此不会推进生命周期。
 */
fun Conversation.incrementDiffusionUserTurn(settings: Settings): Conversation {
    if (isAnonymous) return this
    val bound = bindConfig(settings)
    val config = bound.config ?: return bound
    return bound.copy(
        config = config.copy(diffusionUserTurnCount = config.diffusionUserTurnCount + 1)
    )
}
