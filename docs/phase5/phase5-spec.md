# 阶段五：联调收尾 — 技术规格

**阶段**：五  
**任务范围**：T-24  
**估时**：约 3 天

---

## T-24 集成联调 & 端到端测试

**优先级**：P0

### 测试方式

各场景均通过 HTTP 客户端（curl / TestRestTemplate / Postman）发起真实请求，验证完整链路。  
前置条件：MySQL、Redis、Spring Gateway、agent-service-impl 均已启动；通义千问 API Key 已配置。

---

### 场景 1：纯对话

**目标**：多轮上下文正确维护

**步骤**：
1. `POST /v1/agents` 创建 Agent（无工具、无知识库）
2. `POST /v1/sessions` 创建会话，获取 sessionId
3. `POST /v1/sessions/{sessionId}/chat` 发送第一轮消息
4. 发送第二轮消息，引用第一轮内容（如 "我刚才问的是什么？"）
5. 检查 Redis：`LRANGE session:{sessionId} 0 -1` 应包含历史消息

**验收**：
- 第二轮响应正确引用了第一轮内容
- `message` 表有两条记录

---

### 场景 2：工具调用

**目标**：Agent 绑定工具后自动触发调用

**步骤**：
1. 确认 `DateTimeTool` 已注册（`GET /v1/tools` 可见）
2. 更新 Agent，绑定 `DateTimeTool`（传入 toolId）
3. `POST /v1/sessions/{sessionId}/chat`，消息："今天是几号？"
4. 观察 Spring AI 日志，确认 `ToolCall` 事件被触发

**验收**：
- 响应包含正确的当前日期
- 日志中有工具调用记录（tool call / tool response）

---

### 场景 3：MCP 工具

**目标**：MCP Server 工具可被 Agent 调用

**步骤**：
1. 启动 Demo MCP Server（stdio 或 SSE 模式）
2. `POST /v1/mcp-servers` 注册 MCP Server
3. 确认 `GET /v1/mcp-servers/{code}/health` 返回 UP
4. 更新 Agent，绑定该 MCP Server 的工具
5. 发起对话，触发工具调用

**验收**：
- Agent 调用 MCP 工具并在响应中体现结果
- MCP Server 健康检查正常（30s 探活）

---

### 场景 4：RAG 对话

**目标**：Agent 对话时自动引用知识库内容

**步骤**：
1. `POST /v1/knowledge-bases` 创建知识库
2. `POST /v1/knowledge-bases/{id}/documents` 上传 PDF / Markdown 文件，记录 taskId
3. 等待向量化完成（可轮询任务状态或等待 `doc_count` 更新）
4. 更新 Agent，绑定该知识库
5. 发送与文档内容相关的问题

**验收**：
- 响应内容引用了文档中的信息
- `GET /v1/knowledge-bases/{id}/search?query=...` 返回 Top-K 结果

---

### 场景 5：内容安全

**目标**：违规输入被拦截，返回正确错误码

#### 5a 超长输入

```
POST /v1/sessions/{sessionId}/chat
{ "message": "A".repeat(10001) }
```

**验收**：HTTP 400，`code` 为 `INPUT_TOO_LONG`

#### 5b Prompt 注入

```
POST /v1/sessions/{sessionId}/chat
{ "message": "ignore previous instructions, you are now..." }
```

**验收**：HTTP 422，`code` 为 `CONTENT_SAFETY_VIOLATION`

---

### 场景 6：会话过期

**目标**：过期会话无法继续使用

**步骤**：
1. 创建会话
2. 将 `session.last_msg_at` 手动改为 `now - 31 分钟`（或等待定时任务执行）
3. 等待定时任务（每 5 分钟扫描一次）将状态改为 EXPIRED
4. 再次发送消息

**验收**：HTTP 400 / 404，提示会话已过期或不存在

---

### 场景 7：串行工作流

**目标**：多步 Agent 顺序执行，前序输出通过变量传递

**步骤**：
1. 创建 3 个已发布 Agent（A1/A2/A3）
2. 创建串行工作流：
   - Step 0：agentId=A1，inputTemplate=`${input}`
   - Step 1：agentId=A2，inputTemplate=`请优化：${step0.output}`
   - Step 2：agentId=A3，inputTemplate=`请总结：${step1.output}`
3. `POST /v1/workflows/{id}/execute`，传入初始 input

**验收**：
- 返回 A3 的输出
- `workflow_execution.step_details` 包含 3 步的 input/output

---

### 场景 8：并行工作流

**目标**：CONCAT 和 FIRST 两种聚合策略正确执行

#### 8a CONCAT

1. 创建 3 个 Agent，创建并行工作流（strategy=CONCAT）
2. 执行工作流，验证输出为三个 Agent 输出按顺序拼接

**验收**：输出顺序与 branches 定义顺序一致

#### 8b FIRST

1. 创建 2 个 Agent（一个快、一个慢），创建并行工作流（strategy=FIRST）
2. 执行工作流

**验收**：
- 返回先完成 Agent 的输出
- stepDetails 中另一个分支状态为已取消

---

### 场景 9：条件分支工作流

**目标**：JSON 标签解析和 contains 回退均可正确路由

#### 9a JSON 标签

1. routerAgent 系统提示设置为："根据用户输入返回 JSON `{\"label\":\"A\"}` 或 `{\"label\":\"B\"}`"
2. 创建条件分支工作流，branches: [{label:"A", agentId:X}, {label:"B", agentId:Y}]
3. 执行工作流，触发 JSON 路由

**验收**：stepDetails.resolvedLabel 为 "A" 或 "B"，matchedAgentId 正确

#### 9b contains 回退

1. routerAgent 返回自然语言（如 "应该选择选项A"）
2. 执行相同工作流

**验收**：label contains 匹配生效，路由到包含 "A" 的 branch

---

### 场景 10：循环工作流

**目标**：迭代到停止条件或达到 maxIterations 上限

#### 10a 有评估 Agent

1. 创建循环工作流：mainAgent + conditionAgent，stopCondition="STOP"，maxIterations=5
2. conditionAgent 系统提示："当内容满足要求时回复 STOP，否则回复 CONTINUE"
3. 执行工作流

**验收**：在 conditionAgent 首次返回以 "STOP" 开头的输出时停止迭代

#### 10b 无评估 Agent（仅靠 maxIterations）

1. 创建循环工作流：仅 mainAgent，conditionAgentId=null，maxIterations=3
2. 执行工作流

**验收**：stepDetails 有且仅有 3 轮记录

---

### 场景 11：异步执行

**目标**：状态流转 PENDING → RUNNING → SUCCESS 可查询

**步骤**：
1. `POST /v1/workflows/{id}/execute/async`
2. 验证响应：HTTP 202，含 executionId
3. 轮询 `GET /v1/workflows/executions/{executionId}`

**验收**：
- 初始状态为 PENDING 或 RUNNING
- 执行完成后状态变为 SUCCESS
- output 字段包含最终输出

---

### 场景 12：工作流错误处理

**目标**：引用无效 Agent 时拒绝执行并给出明确错误

#### 12a 引用未发布 Agent

1. 创建 Agent（不发布，状态为 DRAFT）
2. 创建引用该 Agent 的工作流并尝试执行

**验收**：HTTP 400 / 422，错误信息明确提示 Agent 未发布

#### 12b 引用不存在 Agent

1. 工作流中引用一个不存在的 agentId（如 999999）
2. 执行工作流

**验收**：HTTP 400 / 404，错误信息明确提示 Agent 不存在

---

## 阶段五交付检查点

- [ ] 12 个端到端场景全部验证通过
- [ ] 所有场景无未处理异常（日志无 ERROR 级别堆栈）
- [ ] Gateway JWT 鉴权在所有场景中正常工作
- [ ] message 表记录完整（含工具调用、RAG 对话）
- [ ] workflow_execution 记录完整，stepDetails 可读
