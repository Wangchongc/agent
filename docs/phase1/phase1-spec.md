# 阶段一：工程骨架 & 基础链路 — 技术规格

**阶段**：一  
**任务范围**：T-01 ～ T-11  
**估时**：约 1.5 周

---

## T-01 工程初始化

**优先级**：P0

### 模块结构

```
agent-platform/               # 父 POM
├── agent-gateway/            # Spring Cloud Gateway
├── agent-core/               # 公共类库
├── agent-service/
│   ├── agent-service-api/    # 接口 + DTO
│   └── agent-service-impl/   # 业务实现，可独立启动
└── agent-sdk/                # 外部 SDK 封装
```

### 父 POM 依赖版本

| 依赖 | 版本 |
|------|------|
| Spring Boot | 3.x |
| Spring AI | 1.0.x |
| Spring Cloud Gateway | 匹配 Boot 3.x |
| Spring AI Alibaba | 最新稳定 |

### `agent-core` 公共依赖
- Lombok
- MapStruct
- Jackson (databind)
- Commons Lang3

### `agent-service-impl` 业务依赖
- MyBatis-Plus
- MySQL Driver
- spring-data-redis
- Caffeine

### 验收
- 所有模块独立编译通过
- `agent-service-impl` 启动打印 Spring Banner

---

## T-02 数据库初始化

**优先级**：P0

### 数据库
名称：`agent_platform`

### 表清单

| 表名 | 用途 |
|------|------|
| `agent` | Agent 配置 |
| `session` | 会话 |
| `message` | 消息持久化 |
| `model_config` | 模型注册 |
| `tool` | 工具定义 |
| `agent_tool_rel` | Agent-工具关联 |
| `mcp_server` | MCP Server 配置 |
| `knowledge_base` | 知识库 |
| `agent_kb_rel` | Agent-知识库关联 |
| `workflow` | 工作流定义 |
| `workflow_execution` | 工作流执行记录 |

### 初始化数据
- `model_config` 插入一条通义千问（Qwen）模型配置

### 文件位置
```
agent-service-impl/src/main/resources/db/
├── schema.sql
└── data.sql
```

---

## T-03 基础设施配置

**优先级**：P0

### `application.yml` 关键配置

```yaml
spring:
  datasource:           # MySQL DataSource
  data:
    redis:              # StringRedisTemplate + 序列化
  ai:
    alibaba:            # 通义千问接入
      dashscope:
        api-key: ${DASHSCOPE_API_KEY}

cache:
  caffeine:
    chatClientCache:    # maximumSize=500, expireAfterWrite=1h
    toolCache:          # maximumSize=1000, expireAfterWrite=5m
```

### 公共异常类（`agent-core`）

| 类名 | HTTP 状态 | 说明 |
|------|-----------|------|
| `BusinessException` | 400 | 通用业务异常 |
| `ContentSafetyException` | 422 | 内容安全拦截 |
| `InputTooLongException` | 400 | 输入超长 |
| `ModelNotFoundException` | 404 | 模型未找到 |

### `GlobalExceptionHandler`

统一响应格式：
```json
{
  "code": 400,
  "message": "错误描述",
  "data": null
}
```

---

## T-04 JWT 鉴权 & Gateway 路由

**优先级**：P0

### 模块：`agent-gateway`

#### 依赖
- `io.jsonwebtoken:jjwt-api`
- `io.jsonwebtoken:jjwt-impl`
- `io.jsonwebtoken:jjwt-jackson`

#### `JwtAuthFilter`（GlobalFilter）

```java
public class JwtAuthFilter implements GlobalFilter, Ordered {
    // 从 Header 取 Authorization: Bearer {token}
    // 校验签名 + 有效期
    // 失败返回 401 JSON
}
```

白名单（不校验）：
- `POST /auth/login`
- `GET /actuator/health`

#### Gateway 路由配置

```yaml
spring:
  cloud:
    gateway:
      routes:
        - id: service
          uri: http://localhost:8080
          predicates:
            - Path=/v1/**, /auth/**
```

#### `POST /auth/login`（由 `agent-service-impl` 实现）

Request：
```json
{ "username": "admin", "password": "admin123" }
```

Response（200）：
```json
{
  "token": "eyJ...",
  "expiresIn": 86400
}
```

JWT Payload：`userId`、`username`、`exp`（24h）  
账号密码从配置文件读取，无用户体系。

---

## T-05 内容安全

**优先级**：P0  
**说明**：提前到阶段一，因为 T-08 的 AdvisorChainBuilder 组装时依赖 SafetyAdvisor。

### `ContentSafetyService`

```java
public interface ContentSafetyService {
    SafetyCheckResult check(String text);
}

public record SafetyCheckResult(boolean isSafe, String reason) {}
```

检测逻辑：
1. **违禁词**：词库存配置文件，支持热加载（`@RefreshScope` 或 `@Scheduled`）
2. **Prompt 注入**：正则匹配 `ignore instructions`、`you are now`、`forget everything` 等模式

### `SafetyAdvisor`

非 Spring Bean，由构造器注入 `ContentSafetyService`。

```java
public class SafetyAdvisor implements CallAroundAdvisor, StreamAroundAdvisor {
    // 同步路径：
    //   输入长度 > 10000 → throw InputTooLongException
    //   输入安全检测 → 不通过 throw ContentSafetyException
    //   输出安全检测 → 不通过返回屏蔽响应
    //
    // 流式路径：
    //   输入检测同上
    //   输出检测：流结束后检查，不通过记录告警日志（不中断流）
}
```

### 异常映射（GlobalExceptionHandler）

| 异常 | HTTP | 响应 code |
|------|------|-----------|
| `InputTooLongException` | 400 | 40001 |
| `ContentSafetyException` | 422 | 42201 |

---

## T-06 Agent 配置 CRUD

**优先级**：P0  
**依赖**：T-03

### 实体：`AgentDO`

关键字段：`id`、`name`、`systemPrompt`、`modelCode`、`fallbackModelCode`、`memoryType`、`status`、`createdAt`、`updatedAt`

### 接口定义

```
POST   /v1/agents          创建 Agent
GET    /v1/agents          查询列表（分页）
GET    /v1/agents/{id}     查询详情
PUT    /v1/agents/{id}     更新 Agent
DELETE /v1/agents/{id}     删除 Agent
```

### `AgentService`

```java
public interface AgentService {
    AgentVO create(AgentDTO dto);
    AgentVO update(Long id, AgentDTO dto);
    void delete(Long id);           // 有活跃会话则抛 BusinessException
    AgentVO getById(Long id);
    Page<AgentVO> list(int page, int size);
}
```

### DTO / VO 转换
使用 MapStruct：`AgentMapper` 接口。

### 单元测试
`AgentServiceTest`：覆盖 create / update / delete（含活跃会话拒删场景）/ getById / list。

---

## T-07 模型管理

**优先级**：P0  
**依赖**：T-03

### 实体：`ModelConfigDO`

字段：`id`、`modelCode`、`modelName`、`provider`、`apiKey`、`baseUrl`、`enabled`、`fallbackModelCode`

### 接口定义

```
POST /v1/models          注册模型
GET  /v1/models          查询模型列表
```

### `ModelRouter`

```java
public class ModelRouter {
    // DESIGNATED 策略：按 modelCode 从注册表取 ChatModel
    ChatModel route(String modelCode);

    // fallback：主模型抛 ModelUnavailableException 时切换
    ChatModel routeWithFallback(String modelCode, String fallbackModelCode);
}
```

### `ModelRegistrar`（@PostConstruct）

启动时从 `model_config` 表加载所有 `enabled=true` 的模型并注册：

- **Chat 模型**：`QwenChatModel`（通义千问，via Spring AI Alibaba）
- **Embedding 模型**：`text-embedding-v3`（用于 RAG 向量化）

---

## T-08 ChatClientFactory & AdvisorChainBuilder

**优先级**：P0  
**依赖**：T-05、T-06、T-07

### `ChatClientFactory`

```java
public class ChatClientFactory {
    // 缓存 key = agentId:hash(version + toolIds + kbIds)
    ChatClient getChatClient(AgentConfig agentConfig);
    String buildCacheKey(AgentConfig agentConfig);
    void invalidateCache(String agentId);   // 前缀驱逐该 Agent 所有缓存

    // 对话方法
    ChatResponse chat(AgentConfig agentConfig, ChatRequest request);
    Flux<String> chatStream(AgentConfig agentConfig, ChatRequest request);
    ChatResponse chatWithoutMemory(AgentConfig agentConfig, ChatRequest request); // 工作流专用
}
```

缓存实例：`chatClientCache`（Caffeine，maximumSize=500，expireAfterWrite=1h）

### `AdvisorChainBuilder`

```java
public class AdvisorChainBuilder {
    // 完整链（对话用）：SafetyAdvisor → AuditLogAdvisor → MemoryAdvisor → RAGAdvisor(可选)
    List<Advisor> build(AgentConfig agentConfig);

    // 工作流链：SafetyAdvisor → RAGAdvisor(可选)
    List<Advisor> buildForWorkflow(AgentConfig agentConfig);
}
```

RAG Advisor 仅在 `agentConfig.hasKnowledgeBase()` 时加入。

### `AuditLogAdvisor`

非 Spring Bean。

```java
// 生成 requestId（UUID），注入 AdvisedRequest context
// JSON 日志字段：requestId / agentId / sessionId / latencyMs / status
AdvisedRequest.from(request)
    .adviseContext(Map.of("requestId", uuid))
    .build();
```

---

## T-09 会话管理

**优先级**：P0  
**依赖**：T-03

### 实体：`SessionDO`

字段：`id`、`agentId`、`userId`、`status`（ACTIVE/CLOSED/EXPIRED）、`lastMsgAt`、`createdAt`

### `SessionService`

```java
public interface SessionService {
    String createSession(Long agentId, String userId);  // 返回 UUID sessionId
    void closeSession(String sessionId);
    void renewSession(String sessionId);                // 更新 lastMsgAt + 延长 Redis TTL
    void validateSession(String sessionId);             // 非 ACTIVE 则抛异常
}
```

### 过期定时任务

```java
@Scheduled(fixedDelay = 300_000)  // 每 5 分钟
void expireSessions() {
    // lastMsgAt < now - 30min 且 status=ACTIVE → 改为 EXPIRED
}
```

---

## T-10 短期记忆（RedisChatMemory）

**优先级**：P0  
**依赖**：T-03

### `RedisChatMemory`（实现 Spring AI `ChatMemory`）

```java
public class RedisChatMemory implements ChatMemory {
    void add(String conversationId, List<Message> messages);
        // rightPush + expire(TTL)

    List<Message> get(String conversationId, int lastN);
        // range 取最近 N 条

    void clear(String conversationId);
        // delete key
}
```

### 序列化

```java
record MessageDTO(String role, String content, Map<String, Object> metadata) {}
```

反序列化映射：`user` → `UserMessage`，`assistant` → `AssistantMessage`，`system` → `SystemMessage`

### `ChatMemoryFactory`

```java
public interface ChatMemoryFactory {
    ChatMemory create(MemoryConfig config);
    // 当前仅支持 SHORT_TERM → RedisChatMemory
}
```

### 生命周期
关闭会话（`SessionService.closeSession`）时调用 `chatMemory.clear(sessionId)`。

---

## T-11 ChatController & 消息持久化

**优先级**：P0  
**依赖**：T-08、T-09、T-10

### 接口定义

```
POST /v1/sessions/{sessionId}/chat          同步对话
POST /v1/sessions/{sessionId}/chat/stream   流式对话（SSE）
```

### Request / Response

```java
record ChatRequest(
    @NotBlank String message,
    @Min(1) @Max(100) int contextSize  // default 20
) {}

record ChatResponse(String sessionId, String message, String requestId) {}
```

流式接口：`produces = MediaType.TEXT_EVENT_STREAM_VALUE`，返回 `Flux<ServerSentEvent<String>>`

### 流式处理

```java
flux.doOnComplete(() -> {
    sessionService.renewSession(sessionId);
    messagePersistenceService.save(sessionId, userMsg, fullOutput);
})
.doOnError(e -> sink.next(ServerSentEvent.builder()
    .event("error").data(e.getMessage()).build()));
```

### `MessagePersistenceService`

```java
@Async("messagePersistExecutor")
void save(String sessionId, String userMessage, String assistantMessage);
// 写入 message 表：role / content / sessionId / agentId / createdAt
```

---

## 阶段一交付检查点

- [ ] Agent CRUD 全部接口可用
- [ ] 同步对话端到端通（Gateway → Controller → ChatClient → Qwen → 响应）
- [ ] 流式 SSE 端到端通
- [ ] 多轮上下文正确（Redis 可查历史消息）
- [ ] 超长输入被拒绝（HTTP 400）
- [ ] Prompt 注入被拦截（HTTP 422）
- [ ] message 表有完整对话记录
