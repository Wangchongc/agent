# 阶段二：工具体系 — 技术规格

**阶段**：二  
**任务范围**：T-12 ～ T-14  
**估时**：约 1 周

---

## T-12 工具数据模型 & API

**优先级**：P0

### 实体

#### `ToolDO`

| 字段 | 类型 | 说明 |
|------|------|------|
| `id` | Long | 主键 |
| `toolName` | String | 唯一标识 |
| `toolType` | Enum | LOCAL / MCP |
| `category` | String | 工具分类（用于过滤） |
| `description` | String | 工具描述 |
| `serverCode` | String | MCP 类型专用 |
| `enabled` | Boolean | 是否启用 |

#### `AgentToolRelDO`

| 字段 | 类型 | 说明 |
|------|------|------|
| `agentId` | Long | Agent ID |
| `toolId` | Long | 工具 ID |

### 接口定义

```
GET  /v1/tools                       查询工具列表（支持 category 过滤）
POST /v1/tools/{toolName}/invoke     直接调用工具（测试用）
```

查询工具列表 Response：
```json
[
  {
    "toolName": "dateTimeTool",
    "category": "datetime",
    "description": "获取当前日期时间",
    "toolType": "LOCAL",
    "enabled": true
  }
]
```

### Agent 绑定工具

在 `PUT /v1/agents/{id}` 请求体中新增 `toolIds: [1, 2, 3]` 字段，更新时写入 `agent_tool_rel`。

绑定变更后调用：
```java
chatClientFactory.invalidateCache(agentId);
```

### 校验规则
- 单个 Agent 绑定工具数量 ≤ 20

---

## T-13 本地工具注册与调用

**优先级**：P0

### `ToolCallbackManager`

```java
public class ToolCallbackManager {
    // Caffeine 缓存：key=agentId，maximumSize=1000，expireAfterWrite=5min
    ToolCallback[] getTools(Long agentId);      // 从缓存或 DB 加载
    void invalidateToolCache(Long agentId);
    void registerLocalTool(Long toolId, Object toolObject); // MethodToolCallbackProvider
}
```

### `LocalToolRegistry`（@PostConstruct）

扫描所有标注 `@AgentTool` 的 Spring Bean，自动注册到 `ToolCallbackManager`。

```java
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Component
public @interface AgentTool {
    String category() default "";
}
```

### 预置工具实现

| 类名 | 方法 | 说明 |
|------|------|------|
| `DateTimeTool` | `getCurrentDateTime()` | 返回当前日期时间字符串 |
| `CalculatorTool` | `calculate(String expression)` | 四则运算 |
| `WebSearchTool` | `search(String query)` | Mock：返回假数据 |
| `DatabaseQueryTool` | `query(String question)` | Mock：返回假数据（避免 SQL 注入） |
| `SendNotificationTool` | `send(String message)` | 发送钉钉 Webhook（URL 从配置读取） |

各工具类使用 Spring AI `@Tool` 注解标注方法，包含 `description` 字段供 LLM 理解用途。

---

## T-14 MCP 工具集成

**优先级**：P1

### 实体：`McpServerDO`

| 字段 | 类型 | 说明 |
|------|------|------|
| `serverCode` | String | 唯一标识 |
| `name` | String | 展示名 |
| `transportType` | Enum | SSE / STDIO |
| `url` | String | SSE 地址或命令路径 |
| `enabled` | Boolean | 是否启用 |
| `status` | Enum | ONLINE / OFFLINE / CONNECTING |

### 接口定义

```
POST /v1/mcp-servers            注册 MCP Server
GET  /v1/mcp-servers            查询 MCP Server 列表
GET  /v1/mcp-servers/{code}/health  查询健康状态
```

### `McpClientManager`

```java
@Component
public class McpClientManager {
    @PostConstruct
    void init();
    // 从 DB 加载所有 enabled MCP Server，逐个 connect()

    void connect(McpServerConfig config);
    // build McpSyncClient → client.initialize() → new SyncMcpToolCallbackProvider → 存入 providers map

    @Scheduled(fixedDelay = 30_000)
    void healthCheck();
    // 探活，DOWN 则指数退避重连（初始 1s，最大 60s）

    SyncMcpToolCallbackProvider getProvider(String serverCode);
}
```

### ToolCallbackManager 扩展

`loadTools(agentId)` 中处理 `MCP` 类型工具时：
```java
provider = mcpClientManager.getProvider(tool.getServerCode());
// 从 provider 获取 ToolCallback 加入结果列表
```

---

## 阶段二交付检查点

- [ ] Agent 绑定工具后，对话中 LLM 能自动触发工具调用并返回结果
- [ ] 工具缓存变更时正确失效
- [ ] MCP Server 注册后，其工具可被 Agent 调用
- [ ] MCP Server 离线时健康检查触发重连
