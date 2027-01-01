package me.rerere.rikkahub.data.ai.mcp

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import me.rerere.ai.core.InputSchema
import kotlin.uuid.Uuid

/**
 * MCP 暴露状态。
 *
 * - [DISABLED]：彻底关闭，不连接、不同步，也不参与扩散模式目录。
 * - [HIDDEN]：仍连接并同步工具，但普通工具列表不暴露给 AI；只有开启“扩散模式”后才能查询和调用。
 * - [EXPOSED]：正常暴露给 AI 的常规工具列表。
 */
@Serializable
enum class McpExposure {
    DISABLED,
    HIDDEN,
    EXPOSED,
}

@Serializable
data class McpCommonOptions(
    /** 服务器总开关（大类总闸）：关掉只是暂停整台服务器，不连接也不影响工具各自的三态。 */
    val enable: Boolean = true,
    /**
     * 旧版本服务器级“隐藏”状态的遗留字段，只为反序列化兼容保留。
     * 服务器现在只有开 / 关，三态只存在每条工具上；归一化时会清成 false。
     */
    val hidden: Boolean = false,
    val name: String = "",
    val headers: List<Pair<String, String>> = emptyList(),
    val tools: List<McpTool> = emptyList(),
    val oauth: McpOAuthState? = null,
)

/**
 * OAuth 2.1 授权状态，遵循 MCP 授权规范 (2025-11-25)。
 *
 * 持久化了动态客户端注册结果、授权服务器端点以及令牌，用于对需要
 * OAuth 授权的 MCP Server 注入 `Authorization: Bearer` 请求头并支持刷新。
 */
@Serializable
data class McpOAuthState(
    val enabled: Boolean = false,
    val clientId: String? = null,
    val clientSecret: String? = null,
    val authorizationEndpoint: String? = null,
    val tokenEndpoint: String? = null,
    val registrationEndpoint: String? = null,
    val redirectUri: String? = null,
    val scope: String? = null,
    val accessToken: String? = null,
    val refreshToken: String? = null,
    val expiresAt: Long = 0L, // epoch millis, 0 表示未知/不过期
) {
    val isAuthorized: Boolean get() = !accessToken.isNullOrBlank()

    // 脱敏 toString，避免 client_secret / token 随 config 打印到日志
    override fun toString(): String =
        "McpOAuthState(enabled=$enabled, clientId=$clientId, clientSecret=${clientSecret.masked()}, " +
            "authorizationEndpoint=$authorizationEndpoint, tokenEndpoint=$tokenEndpoint, " +
            "registrationEndpoint=$registrationEndpoint, redirectUri=$redirectUri, scope=$scope, " +
            "accessToken=${accessToken.masked()}, refreshToken=${refreshToken.masked()}, expiresAt=$expiresAt)"

    private fun String?.masked(): String = when {
        this == null -> "null"
        isBlank() -> "***"
        else -> "***(${length})"
    }
}

@Serializable
data class McpTool(
    val enable: Boolean = true,
    /** enable=true + hidden=true 表示工具对 AI 普通工具列表隐藏，但可被扩散模式查询。 */
    val hidden: Boolean = false,
    val name: String = "",
    val description: String? = null,
    val inputSchema: InputSchema? = null,
    val needsApproval: Boolean = false,
) {
    val exposure: McpExposure
        get() = when {
            !enable -> McpExposure.DISABLED
            hidden -> McpExposure.HIDDEN
            else -> McpExposure.EXPOSED
        }

    fun withExposure(value: McpExposure): McpTool = copy(
        enable = value != McpExposure.DISABLED,
        hidden = value == McpExposure.HIDDEN,
    )
}

/**
 * System API 类型 stdio MCP 的高级启动选项。
 *
 * 默认使用应用 UID；开启 [runAsRoot] 后通过打包的 su 启动，并可把
 * [suArguments] 原样传给 su，例如 KernelSU 的 `-G 3003,9997 10330`。
 * [mountNamespacePid] 默认 1（init namespace），这样才能访问 Termux 等
 * 应用私有目录；设为 0 表示留在当前 namespace。
 */
@Serializable
data class StdioProcessOptions(
    val runAsRoot: Boolean = false,
    val suArguments: String = "",
    val mountNamespacePid: Int = 1,
    /** 非空时通过 setpriv 切换到自定义 UID，而不是把 -G/UID 交给 su。 */
    val runAsUid: Int? = null,
    val runAsGid: Int? = null,
    val runAsGroups: List<Int> = emptyList(),
    /** 自定义 UID 仍保留 DAC 能力，才能读取 Termux 等 700 私有目录。 */
    val grantDacAccess: Boolean = true,
)

@Serializable
sealed class McpServerConfig {
    abstract val id: Uuid
    abstract val commonOptions: McpCommonOptions

    abstract fun clone(
        id: Uuid = this.id,
        commonOptions: McpCommonOptions = this.commonOptions
    ): McpServerConfig

    @Serializable
    @SerialName("sse")
    data class SseTransportServer(
        override val id: Uuid = Uuid.random(),
        override val commonOptions: McpCommonOptions = McpCommonOptions(),
        val url: String = "",
    ) : McpServerConfig() {
        override fun clone(id: Uuid, commonOptions: McpCommonOptions): McpServerConfig {
            return copy(id = id, commonOptions = commonOptions)
        }
    }

    @Serializable
    @SerialName("streamable_http")
    data class StreamableHTTPServer(
        override val id: Uuid = Uuid.random(),
        override val commonOptions: McpCommonOptions = McpCommonOptions(),
        val url: String = "",
    ) : McpServerConfig() {
        override fun clone(id: Uuid, commonOptions: McpCommonOptions): McpServerConfig {
            return copy(id = id, commonOptions = commonOptions)
        }
    }

    /**
     * 在本地私有 Rootfs 工作区中启动 MCP Server，通过 stdio 传输 JSON-RPC。
     *
     * [command] 是完整的 shell 命令，在 [workspaceId] 对应工作区的 `/workspace` 中执行。
     * MCP Server 的 stdout 必须是 JSON-RPC stdio 协议输出；stderr 作为日志读取。
     */
    @Serializable
    @SerialName("stdio")
    data class StdioServer(
        override val id: Uuid = Uuid.random(),
        override val commonOptions: McpCommonOptions = McpCommonOptions(),
        val workspaceId: String = "",
        val command: String = "",
        val cwd: String = "",
        val processOptions: StdioProcessOptions = StdioProcessOptions(),
    ) : McpServerConfig() {
        override fun clone(id: Uuid, commonOptions: McpCommonOptions): McpServerConfig {
            return copy(id = id, commonOptions = commonOptions)
        }
    }
}

/** MCP Server 的连接地址（作为 OAuth 的 canonical resource 标识）。 */
val McpServerConfig.serverUrl: String
    get() = when (this) {
        is McpServerConfig.SseTransportServer -> url
        is McpServerConfig.StreamableHTTPServer -> url
        // stdio server 没有 HTTP resource；OAuth 不适用于本地 stdio。
        is McpServerConfig.StdioServer -> ""
    }

/**
 * 服务器自身的总开关（只有开 / 关，没有三态）。
 *
 * 关掉只是暂停整台服务器：不连接、不同步；服务器里每条工具的三态原样保留。
 * 同时把旧数据可能残留的服务器级 `hidden` 清成 false。
 */
fun McpServerConfig.withEnabled(enabled: Boolean): McpServerConfig =
    clone(commonOptions = commonOptions.copy(enable = enabled, hidden = false))
