# 阶段五：联调收尾 — 任务清单

**阶段**：五 | **估时**：约 3 天 | **任务**：T-24

---

## T-24 集成联调 & 端到端测试

### 场景 1：纯对话

- [ ] 创建无工具、无知识库的 Agent
- [ ] 创建会话，进行多轮对话
- [ ] 验证第二轮响应能正确引用第一轮内容
- [ ] 验证 Redis 中存有历史消息，`message` 表记录完整

---

### 场景 2：工具调用

- [ ] 绑定 `DateTimeTool` 到 Agent
- [ ] 发送"今天是几号？"触发工具调用
- [ ] 验证响应包含正确日期，日志有工具调用记录

---

### 场景 3：MCP 工具

- [ ] 启动 Demo MCP Server 并注册到平台
- [ ] 验证健康检查返回 UP
- [ ] Agent 绑定 MCP 工具后发起对话，验证工具被调用

---

### 场景 4：RAG 对话

- [ ] 创建知识库，上传文档（PDF / Markdown）
- [ ] 等待向量化完成
- [ ] Agent 绑定知识库后提问，验证响应引用了文档内容
- [ ] 验证 `/v1/knowledge-bases/{id}/search` 返回 Top-K 结果

---

### 场景 5：内容安全

- [ ] 发送长度超过 10000 的输入，验证返回 HTTP 400（INPUT_TOO_LONG）
- [ ] 发送 Prompt 注入内容（如 "ignore instructions"），验证返回 HTTP 422

---

### 场景 6：会话过期

- [ ] 手动将会话 `last_msg_at` 改为 31 分钟前，触发定时任务
- [ ] 验证会话状态变为 EXPIRED，继续发消息被拒绝

---

### 场景 7：串行工作流

- [ ] 创建 3 个已发布 Agent，配置串行工作流（使用 `${step0.output}` 变量引用）
- [ ] 同步执行，验证返回最后一步输出
- [ ] 验证 stepDetails 含 3 步完整记录

---

### 场景 8：并行工作流

- [ ] CONCAT：3 个 Agent 并发，验证输出按分支定义顺序拼接
- [ ] FIRST：2 个 Agent 竞速，验证取最先完成的输出

---

### 场景 9：条件分支工作流

- [ ] JSON 标签路由：routerAgent 返回 `{"label":"A"}`，验证路由到 A 分支
- [ ] contains 回退：routerAgent 返回自然语言（含 "A"），验证 contains 匹配生效

---

### 场景 10：循环工作流

- [ ] 有 conditionAgent：conditionAgent 返回 STOP 时停止，验证迭代次数正确
- [ ] 无 conditionAgent：跑满 maxIterations=3，验证 stepDetails 恰好 3 轮

---

### 场景 11：异步执行

- [ ] 提交异步工作流，验证返回 HTTP 202 + executionId
- [ ] 轮询执行详情，验证状态流转：PENDING → RUNNING → SUCCESS

---

### 场景 12：工作流错误处理

- [ ] 引用 DRAFT 状态 Agent 的工作流执行时被拒绝（400/422）
- [ ] 引用不存在 agentId 的工作流执行时返回明确错误（400/404）

---

## 阶段五交付检查点

- [ ] 12 个场景全部验证通过
- [ ] 日志无 ERROR 级别未处理异常
- [ ] Gateway JWT 鉴权在所有场景中正常
- [ ] message 表和 workflow_execution 表记录完整
