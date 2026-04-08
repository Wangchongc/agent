# 阶段二：工具体系 — 任务清单

**阶段**：二 | **估时**：约 1 周 | **任务**：T-12 ～ T-14

---

## T-12 工具数据模型 & API

- [ ] 创建 `ToolDO` 实体 + `AgentToolRelDO` 实体 + 对应 Mapper
- [ ] 实现 `GET /v1/tools`（支持 category 参数过滤）
- [ ] 实现 `POST /v1/tools/{toolName}/invoke`（直接调用工具，用于测试）
- [ ] Agent 更新接口支持传入 toolIds 列表，写入 `agent_tool_rel`
- [ ] 修改工具绑定后调用 `chatClientFactory.invalidateCache(agentId)`
- [ ] 校验：单个 Agent 绑定工具不超过 20 个

---

## T-13 本地工具注册与调用

- [ ] 实现 `ToolCallbackManager`：
  - [ ] Caffeine 缓存（key=agentId，maximumSize=1000，expireAfterWrite=5min）
  - [ ] `getTools(agentId)` 从缓存或 DB 加载 `ToolCallback[]`
  - [ ] `invalidateToolCache(agentId)`
  - [ ] `registerLocalTool(toolId, toolObject)` → `MethodToolCallbackProvider`
- [ ] 实现 `LocalToolRegistry`（@PostConstruct）：扫描 `@AgentTool` Bean 并自动注册
- [ ] 实现 5 个预置工具类：
  - [ ] `DateTimeTool` — 返回当前日期时间
  - [ ] `CalculatorTool` — 四则运算
  - [ ] `WebSearchTool` — mock 实现（返回假数据）
  - [ ] `DatabaseQueryTool` — mock 实现（返回假数据）
  - [ ] `SendNotificationTool` — 发送钉钉 Webhook（URL 读配置）

---

## T-14 MCP 工具集成

- [ ] 创建 `McpServerDO` 实体 + `McpServerMapper`
- [ ] 实现 `McpServerController`（注册、查询列表、查询健康状态）
- [ ] 实现 `McpClientManager`：
  - [ ] `@PostConstruct init()`：从 DB 加载所有 enabled MCP Server，逐个建立连接
  - [ ] `connect(config)`：build `McpSyncClient` → `initialize()` → 存入 providers map
  - [ ] `@Scheduled healthCheck()`：每 30s 探活，DOWN 则指数退避重连（最大 60s）
  - [ ] `getProvider(serverCode)` 供 ToolCallbackManager 调用
- [ ] `ToolCallbackManager.loadTools()` 中处理 MCP 类型工具

---

## 阶段二交付检查点

- [ ] Agent 绑定工具后在对话中能自动触发工具调用
- [ ] MCP Server 注册后工具可被 Agent 调用
