# 阶段四：多 Agent 编排 — 任务清单

**阶段**：四 | **估时**：约 1.5 周 | **任务**：T-18 ～ T-23

---

## T-18 工作流数据模型 & CRUD API

- [ ] 创建 `WorkflowDO` 实体 + `WorkflowExecutionDO` 实体 + 对应 Mapper
- [ ] 实现 `WorkflowService`：
  - [ ] create / update / delete / getById / list
  - [ ] 校验：引用的所有 agentId 必须为 PUBLISHED 状态
  - [ ] 校验：串行 steps ≤ 10，并行 branches ≤ 8，循环 maxIterations ≤ 10
  - [ ] 发布/下线状态管理
- [ ] 实现 `WorkflowController`（CRUD 5 个接口）
- [ ] 定义四模式 Config DTO：`SequentialConfig`、`ParallelConfig`、`ConditionalConfig`、`LoopConfig`、`StepConfig`、`BranchConfig`

---

## T-19 编排引擎基础框架

- [ ] 实现 `WorkflowContext`：
  - [ ] `setStepOutput(index, output)` — 串行步骤输出存变量
  - [ ] `setVariable(key, value)` — 循环变量更新
  - [ ] `render(template)` — `${key}` 模板替换，null 时返回 lastOutput 或 input
- [ ] 实现 `AgentInvoker`：
  - [ ] 校验 Agent 为 PUBLISHED 状态
  - [ ] 调用 `chatClientFactory.chatWithoutMemory()`
- [ ] 实现 `WorkflowEngine`：
  - [ ] `execute()` 同步执行
  - [ ] `executeAsync()` 异步执行（虚拟线程池，立即返回 executionId）
  - [ ] 状态流转：PENDING → RUNNING → SUCCESS / FAILED
  - [ ] 异常：catch 后更新 FAILED 并记录 errorMessage
- [ ] 在 `WorkflowController` 追加执行接口：
  - [ ] `POST /v1/workflows/{workflowId}/execute`（同步，200）
  - [ ] `POST /v1/workflows/{workflowId}/execute/async`（异步，202）
  - [ ] `GET /v1/workflows/executions/{executionId}`（查询详情）

---

## T-20 SequentialExecutor（串行模式）

- [ ] 解析 `SequentialConfig`，按 steps 顺序执行
- [ ] 每步通过 `ctx.render(inputTemplate)` 渲染输入
- [ ] 每步通过 `agentInvoker.invoke()` 调用 Agent
- [ ] 通过 `ctx.setStepOutput(i, output)` 记录输出（支持 `${step0.output}` 变量引用）
- [ ] 将 stepDetails（agentId、input、output）写入 execution 记录

---

## T-21 ParallelExecutor（并行模式）

- [ ] 解析 `ParallelConfig`，所有 branch 使用虚拟线程并发执行
- [ ] 实现 CONCAT 策略：等待全部完成，按分支定义顺序拼接
- [ ] 实现 FIRST 策略：`CompletableFuture.anyOf()` 竞速，率先完成即采纳，cancel 其余
- [ ] 实现 SUMMARIZE 策略：等全部完成，合并结果再通过 summarizeAgentId 二次摘要
- [ ] 将 stepDetails（各分支 agentId、input、output）写入 execution 记录

---

## T-22 ConditionalExecutor（条件分支模式）

- [ ] 解析 `ConditionalConfig`
- [ ] Step 1：调用 routerAgent 获取原始输出
- [ ] Step 2：`resolveLabel()`：优先 JSON 解析 `{"label":"xxx"}`，失败则取原始文本
- [ ] Step 3：`matchBranch()`：精确匹配 → contains 回退匹配 → defaultBranch 兜底
- [ ] Step 4：执行匹配到的分支 Agent
- [ ] 将 stepDetails（routerRawOutput、resolvedLabel、matchedAgentId、branchInput、output）写入 execution 记录

---

## T-23 LoopExecutor（循环模式）

- [ ] 解析 `LoopConfig`
- [ ] 第一轮用 `inputTemplate`，后续轮次用 `iterInputTemplate`（null 则沿用 `${lastOutput}`）
- [ ] 每轮执行后调用 conditionAgent 评估，输出以 `stopCondition` 开头则停止
- [ ] `conditionAgentId` 为 null 时仅靠 maxIterations 停止
- [ ] 安全上限：maxIterations 最大 10
- [ ] 将 stepDetails（每轮 iterInput、lastOutput、verdict、shouldStop）写入 execution 记录

---

## 阶段四交付检查点

- [ ] 串行工作流：多步 Agent 顺序执行，前序输出正确传递
- [ ] 并行工作流（CONCAT）：结果按定义顺序拼接
- [ ] 并行工作流（FIRST）：竞速取最先完成的分支
- [ ] 条件分支工作流：JSON 解析 + contains 回退匹配正确路由
- [ ] 循环工作流：迭代到停止条件或最大次数
- [ ] 同步执行返回最终结果；异步执行返回 202 + executionId
- [ ] 工作流执行记录可查询，含各步骤输入/输出
- [ ] 引用未发布 Agent 的工作流不能执行
