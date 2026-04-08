# 阶段四：多 Agent 编排 — 技术规格

**阶段**：四  
**任务范围**：T-18 ～ T-23  
**估时**：约 1.5 周

---

## T-18 工作流数据模型 & CRUD API

**优先级**：P0

### 实体

#### `WorkflowDO`

| 字段 | 类型 | 说明 |
|------|------|------|
| `id` | Long | 主键 |
| `name` | String | 工作流名称 |
| `mode` | Enum | SEQUENTIAL / PARALLEL / CONDITIONAL / LOOP |
| `configJson` | String | 序列化的模式配置（JSON） |
| `status` | Enum | DRAFT / PUBLISHED / OFFLINE |
| `createdAt` | LocalDateTime | 创建时间 |
| `updatedAt` | LocalDateTime | 更新时间 |

#### `WorkflowExecutionDO`

| 字段 | 类型 | 说明 |
|------|------|------|
| `id` | String | UUID，executionId |
| `workflowId` | Long | 关联工作流 |
| `userId` | String | 发起用户 |
| `status` | Enum | PENDING / RUNNING / SUCCESS / FAILED |
| `input` | String | 初始输入 |
| `output` | String | 最终输出 |
| `stepDetails` | String | 各步骤详情（JSON） |
| `errorMessage` | String | 失败原因 |
| `startedAt` | LocalDateTime | 开始时间 |
| `finishedAt` | LocalDateTime | 结束时间 |

### Config DTO

```java
record SequentialConfig(List<StepConfig> steps) {}
record ParallelConfig(List<BranchConfig> branches, AggregationStrategy strategy, Long summarizeAgentId) {}
record ConditionalConfig(Long routerAgentId, String routerInputTemplate, List<BranchConfig> branches, Long defaultAgentId) {}
record LoopConfig(Long agentId, int maxIterations, String inputTemplate, String iterInputTemplate, Long conditionAgentId, String stopCondition) {}
record StepConfig(Long agentId, String inputTemplate) {}
record BranchConfig(String label, Long agentId, String inputTemplate) {}

enum AggregationStrategy { CONCAT, FIRST, SUMMARIZE }
```

### 接口定义

```
POST   /v1/workflows                工作流创建
GET    /v1/workflows                查询列表（支持分页）
GET    /v1/workflows/{workflowId}   查询详情
PUT    /v1/workflows/{workflowId}   更新
DELETE /v1/workflows/{workflowId}   删除
```

### `WorkflowService` 校验规则

- 引用的所有 `agentId` 必须处于 PUBLISHED 状态
- 串行模式：`steps.size() ≤ 10`
- 并行模式：`branches.size() ≤ 8`
- 循环模式：`maxIterations ≤ 10`

---

## T-19 编排引擎基础框架

**优先级**：P0  
**依赖**：T-08（`chatWithoutMemory`）、T-18

### `WorkflowContext`

```java
public class WorkflowContext {
    private final String input;
    private final Map<String, Object> variables = new HashMap<>();

    void setStepOutput(int index, String output);
        // key = "step{index}.output"

    void setVariable(String key, String value);
        // 循环模式更新变量

    String render(String template);
        // ${key} → variables 中对应值
        // template 为 null 时返回 lastOutput，lastOutput 为 null 时返回 input
}
```

### `AgentInvoker`

```java
@Component
public class AgentInvoker {
    String invoke(Long agentId, String input);
    // 1. agentConfigService.getPublishedById(agentId) — 非 PUBLISHED 抛异常
    // 2. chatClientFactory.chatWithoutMemory(agentConfig, request)
    // 3. 返回 response.getResult().getOutput().getContent()
}
```

### `WorkflowEngine`

```java
@Component
public class WorkflowEngine {
    // 同步执行，返回最终输出
    WorkflowResult execute(WorkflowDO workflow, String input, String userId);

    // 异步执行，立即返回 executionId（虚拟线程池）
    String executeAsync(WorkflowDO workflow, String input, String userId);

    // 状态流转：PENDING → RUNNING → SUCCESS / FAILED
    // 异常：catch 后更新 execution 为 FAILED，记录 errorMessage
}
```

### 追加执行接口

```
POST /v1/workflows/{workflowId}/execute          同步执行（返回 200 + 最终输出）
POST /v1/workflows/{workflowId}/execute/async    异步执行（返回 202 + executionId）
GET  /v1/workflows/executions/{executionId}      查询执行详情
```

---

## T-20 SequentialExecutor（串行模式）

**优先级**：P0  
**依赖**：T-19

### 执行逻辑

```java
String execute(SequentialConfig config, WorkflowContext ctx) {
    for (int i = 0; i < config.steps().size(); i++) {
        StepConfig step = config.steps().get(i);
        String input = ctx.render(step.inputTemplate());
        String output = agentInvoker.invoke(step.agentId(), input);
        ctx.setStepOutput(i, output);
    }
    return ctx.render(null);  // 返回最后一步输出
}
```

### stepDetails 格式（写入 execution）

```json
[
  { "index": 0, "agentId": 1, "input": "...", "output": "..." },
  { "index": 1, "agentId": 2, "input": "...", "output": "..." }
]
```

---

## T-21 ParallelExecutor（并行模式）

**优先级**：P0  
**依赖**：T-19

### 三种聚合策略

#### CONCAT

```java
List<CompletableFuture<BranchResult>> futures = branches.stream()
    .map(b -> CompletableFuture.supplyAsync(() -> invoke(b), virtualThreadPool))
    .toList();
CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();
// 按 branches 定义顺序拼接结果
```

#### FIRST

```java
CompletableFuture<Object> first = CompletableFuture.anyOf(futures.toArray(...));
first.join();  // 取最先完成的 future 结果
futures.forEach(f -> f.cancel(true));  // cancel 其余
```

#### SUMMARIZE

```java
// 1. 等待全部完成（同 CONCAT）
// 2. 拼接所有输出
// 3. agentInvoker.invoke(config.summarizeAgentId(), combinedOutput)
```

### stepDetails 格式

```json
[
  { "branchLabel": "A", "agentId": 1, "input": "...", "output": "..." },
  { "branchLabel": "B", "agentId": 2, "input": "...", "output": "..." }
]
```

---

## T-22 ConditionalExecutor（条件分支模式）

**优先级**：P0  
**依赖**：T-19

### 执行流程

```java
// Step 1: 调用 routerAgent
String rawOutput = agentInvoker.invoke(config.routerAgentId(), ctx.render(config.routerInputTemplate()));

// Step 2: label 解析（resolveLabel）
String label = tryParseJson(rawOutput, "label")    // 优先 JSON: {"label":"xxx"}
            ?? rawOutput.trim();                   // 回退：原始文本

// Step 3: 分支匹配（matchBranch）
BranchConfig matched = branches.stream()
    .filter(b -> b.label().equalsIgnoreCase(label))        // 精确匹配
    .or(() -> branches.stream()
        .filter(b -> label.contains(b.label())))            // contains 回退
    .findFirst()
    .orElse(defaultBranch);

// Step 4: 执行匹配分支
String output = agentInvoker.invoke(matched.agentId(), ctx.render(matched.inputTemplate()));
```

### stepDetails 格式

```json
{
  "routerRawOutput": "...",
  "resolvedLabel": "labelA",
  "matchedAgentId": 3,
  "branchInput": "...",
  "output": "..."
}
```

---

## T-23 LoopExecutor（循环模式）

**优先级**：P0  
**依赖**：T-19

### 执行逻辑

```java
String execute(LoopConfig config, WorkflowContext ctx) {
    int maxIter = Math.min(config.maxIterations(), 10);  // 安全上限
    String lastOutput = null;

    for (int i = 0; i < maxIter; i++) {
        // 渲染输入：第一轮用 inputTemplate，后续用 iterInputTemplate（null 时用 lastOutput）
        String iterInput = (i == 0)
            ? ctx.render(config.inputTemplate())
            : ctx.render(config.iterInputTemplate() != null ? config.iterInputTemplate() : "${lastOutput}");

        lastOutput = agentInvoker.invoke(config.agentId(), iterInput);
        ctx.setVariable("lastOutput", lastOutput);

        // 评估停止条件
        if (config.conditionAgentId() != null) {
            String verdict = agentInvoker.invoke(config.conditionAgentId(), lastOutput);
            boolean shouldStop = verdict.trim().toLowerCase().startsWith(config.stopCondition().toLowerCase());
            // 记录 stepDetail...
            if (shouldStop) break;
        }
    }
    return lastOutput;
}
```

### stepDetails 格式（每轮）

```json
[
  { "iteration": 0, "iterInput": "...", "lastOutput": "...", "verdict": "继续", "shouldStop": false },
  { "iteration": 1, "iterInput": "...", "lastOutput": "...", "verdict": "STOP", "shouldStop": true }
]
```

---

## 阶段四交付检查点

- [ ] 串行工作流：多步 Agent 顺序执行，前序输出正确传递
- [ ] 并行工作流（CONCAT）：结果按定义顺序拼接
- [ ] 并行工作流（FIRST）：竞速取最先完成的分支
- [ ] 条件分支：JSON 解析 + contains 回退匹配正确路由
- [ ] 循环工作流：迭代到停止条件或最大次数
- [ ] 同步执行返回最终结果；异步执行返回 202 + executionId
- [ ] 工作流执行记录可查询，含各步骤输入/输出
- [ ] 引用未发布 Agent 的工作流不能执行
