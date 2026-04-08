# 阶段一：工程骨架 & 基础链路 — 任务清单

**阶段**：一 | **估时**：约 1.5 周 | **任务**：T-01 ～ T-11

---

## T-01 工程初始化

- [ ] 创建父 POM，定义 `agent-gateway`、`agent-core`、`agent-service-api`、`agent-service-impl`、`agent-sdk` 五个模块
- [ ] 父 POM 统一管理依赖版本（Spring Boot 3.x、Spring AI 1.0.x、Spring Cloud Gateway、Spring AI Alibaba）
- [ ] `agent-core` 添加公共依赖：Lombok、MapStruct、Jackson、Commons Lang3
- [ ] `agent-service-impl` 添加业务依赖：MyBatis-Plus、MySQL Driver、Redis、Caffeine
- [ ] 各模块独立编译通过，`agent-service-impl` 能启动到 Banner

---

## T-02 数据库初始化

- [ ] 创建数据库 `agent_platform`
- [ ] 建表：`agent`、`session`、`message`、`model_config`
- [ ] 建表：`tool`、`agent_tool_rel`、`mcp_server`
- [ ] 建表：`knowledge_base`、`agent_kb_rel`
- [ ] 建表：`workflow`、`workflow_execution`
- [ ] 初始化数据：插入一条 Qwen 模型配置到 `model_config`
- [ ] 编写 `schema.sql` 和 `data.sql` 放入 `resources/db/`

---

## T-03 基础设施配置

- [ ] `application.yml` 配置 MySQL DataSource + MyBatis-Plus
- [ ] 配置 Redis（StringRedisTemplate + JSON 序列化）
- [ ] 配置 Caffeine（`chatClientCache`、`toolCache` 两个实例）
- [ ] 配置 Spring AI 接入通义千问（`spring.ai.alibaba.*`）
- [ ] 编写 `GlobalExceptionHandler`，统一返回 `{code, message, data}`
- [ ] 定义公共异常类：`BusinessException`、`ContentSafetyException`、`InputTooLongException`、`ModelNotFoundException`

---

## T-04 JWT 鉴权 & Gateway 路由

- [ ] `agent-gateway` 引入 jjwt 依赖
- [ ] 实现 `JwtAuthFilter`（GlobalFilter）：校验 `Authorization: Bearer {token}`，失败返回 401
- [ ] 配置白名单放行：`/auth/login`、`/actuator/health`
- [ ] Gateway 路由配置：转发 `/v1/**`、`/auth/**` 到 `agent-service-impl`（localhost:8080）
- [ ] `agent-service-impl` 实现 `POST /auth/login`（账号密码读配置文件）
- [ ] login 成功返回 JWT Token（有效期 24h，含 userId/username）

---

## T-05 内容安全

- [ ] 实现 `ContentSafetyService`：违禁词检测（配置文件词库，支持热加载）
- [ ] 实现 Prompt 注入检测：正则匹配常见注入模式
- [ ] 定义 `SafetyCheckResult(isSafe, reason)`
- [ ] 实现 `SafetyAdvisor`（非 Spring Bean，构造器注入），同时实现同步 + 流式 Advisor
  - [ ] 输入长度 > 10000 → 抛 `InputTooLongException`
  - [ ] 输入不安全 → 抛 `ContentSafetyException`
  - [ ] 同步输出不安全 → 返回屏蔽响应
  - [ ] 流式输出不安全 → 流结束后记录告警日志
- [ ] `GlobalExceptionHandler` 将自定义异常转为 400/422 响应

---

## T-06 Agent 配置 CRUD

- [ ] 创建 `AgentDO` 实体类 + `AgentMapper`（MyBatis-Plus）
- [ ] 实现 `AgentService` 接口 + `AgentServiceImpl`（create / update / delete / getById / list）
- [ ] 实现 `AgentController`（5 个 REST 接口，入参 @Valid 校验）
- [ ] 实现 `AgentDTO` / `AgentVO` 转换（MapStruct）
- [ ] 删除 Agent 时校验：有活跃会话则拒绝删除
- [ ] 编写 `AgentServiceTest` 单元测试（覆盖 CRUD 主流程）

---

## T-07 模型管理

- [ ] 创建 `ModelConfigDO` 实体 + `ModelConfigRepository`
- [ ] 实现 `ModelConfigController`（注册模型、查询模型列表）
- [ ] 实现 `ModelRouter`（DESIGNATED 策略，按 modelCode 路由）
- [ ] 实现 `routeWithFallback()`：主模型不可用时切换 fallback
- [ ] 实现 `ModelRegistrar`（@PostConstruct）：启动时从 DB 加载并注册所有启用模型
- [ ] 注册通义千问 Chat 模型（`QwenChatModel`）
- [ ] 注册通义千问 Embedding 模型（`text-embedding-v3`）

---

## T-08 ChatClientFactory & AdvisorChainBuilder

- [ ] 实现 `ChatClientFactory`：
  - [ ] Caffeine 缓存，key = `agentId:hash(version + toolIds + kbIds)`
  - [ ] `getChatClient(agentConfig)` + `buildCacheKey(agentConfig)`
  - [ ] `invalidateCache(agentId)`（前缀驱逐）
  - [ ] `chat()`、`chatStream()`（返回 `Flux<String>`）、`chatWithoutMemory()`（工作流专用）
- [ ] 实现 `AdvisorChainBuilder`：
  - [ ] `build()`：完整链（Safety → AuditLog → Memory → RAG）
  - [ ] `buildForWorkflow()`：工作流链（Safety → RAG）
  - [ ] RAG Advisor 仅在 `agentConfig.hasKnowledgeBase()` 时加入
- [ ] 实现 `AuditLogAdvisor`（非 Spring Bean）：生成 requestId，记录 JSON 审计日志

---

## T-09 会话管理

- [ ] 创建 `SessionDO` 实体 + `SessionMapper`
- [ ] 实现 `SessionService`：
  - [ ] `createSession(agentId, userId)` → 返回 UUID sessionId
  - [ ] `closeSession(sessionId)` → 状态改 CLOSED
  - [ ] `renewSession(sessionId)` → 更新 lastMsgAt，延长 Redis TTL
  - [ ] `validateSession(sessionId)` → 非 ACTIVE 则抛异常
- [ ] 过期定时任务：每 5 分钟扫描 `lastMsgAt < now - 30min` 的 ACTIVE 会话，改为 EXPIRED

---

## T-10 短期记忆（RedisChatMemory）

- [ ] 实现 `RedisChatMemory`（Spring AI `ChatMemory` 接口）：
  - [ ] `add(conversationId, messages)` → rightPush + expire
  - [ ] `get(conversationId, lastN)` → range 取最近 N 条
  - [ ] `clear(conversationId)` → delete key
  - [ ] Jackson JSON 序列化/反序列化（`MessageDTO` record）
- [ ] 实现 `ChatMemoryFactory`（目前仅支持 SHORT_TERM）
- [ ] 关闭会话时调用 `chatMemory.clear(sessionId)`

---

## T-11 ChatController & 消息持久化

- [ ] 实现 `ChatController`：
  - [ ] `POST /v1/sessions/{sessionId}/chat` → 同步对话
  - [ ] `POST /v1/sessions/{sessionId}/chat/stream` → SSE 流式对话
  - [ ] 流式 `doOnComplete` 中调用 `sessionService.renewSession()`
  - [ ] 流式异常时发 `event:error` 事件，不直接断流
- [ ] 定义 `ChatRequest(message, contextSize=20)` 和 `ChatResponse`
- [ ] 实现 `MessagePersistenceService`（`@Async` 异步写 message 表）
- [ ] 编写集成测试（MockMvc 测试同步接口）

---

## 阶段一交付检查点

- [ ] Agent CRUD 全部接口可用
- [ ] 同步对话端到端通（Gateway → Controller → ChatClient → Qwen → 响应）
- [ ] 流式 SSE 端到端通
- [ ] 多轮上下文正确（Redis 可查历史消息）
- [ ] 超长输入被拒绝（HTTP 400）
- [ ] Prompt 注入被拦截（HTTP 422）
- [ ] message 表有完整对话记录
