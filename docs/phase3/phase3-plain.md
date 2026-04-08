# 阶段三：知识库 RAG — 任务清单

**阶段**：三 | **估时**：约 1 周 | **任务**：T-15 ～ T-17

---

## T-15 知识库数据模型 & API

- [ ] 创建 `KnowledgeBaseDO` 实体 + `AgentKbRelDO` 实体 + 对应 Mapper
- [ ] 实现 `POST /v1/knowledge-bases`（创建知识库）
- [ ] 实现 `GET /v1/knowledge-bases`（查询列表）
- [ ] 实现 `DELETE /v1/knowledge-bases/{id}`（删除，同时清除向量数据）
- [ ] Agent 更新接口支持传入 kbIds 列表，写入 `agent_kb_rel`
- [ ] 修改知识库绑定后调用 `chatClientFactory.invalidateCache(agentId)`

---

## T-16 文档解析与向量化

- [ ] 实现 `DocumentParser`：按文件后缀路由到对应 Reader（PDF / Markdown / TXT）
- [ ] 配置 `TokenTextSplitter`（chunkSize=512，overlap=128）
- [ ] 实现 `VectorStoreRegistry`：按 kbId 管理 VectorStore 实例（dev=Simple，prod=Milvus）
- [ ] 实现 `KnowledgeBaseService.importDocument()`（`@Async`，线程池 coreSize=2/maxSize=4）：
  - [ ] 解析文档 → 打 metadata（kb_id、source、import_time）→ 向量入库
  - [ ] 更新 `knowledge_base` 表的 docCount、chunkCount
- [ ] 实现 `POST /v1/knowledge-bases/{id}/documents`（上传文档，异步返回 taskId）

---

## T-17 RAG 检索接口 & Advisor 集成

- [ ] 实现 `GET /v1/knowledge-bases/{id}/search`（直接检索，返回 Top-K + 相似度）
- [ ] 在 `AdvisorChainBuilder` 中集成 `QuestionAnswerAdvisor`：
  - [ ] 仅在 `agentConfig.hasKnowledgeBase()` 时加入
  - [ ] 使用 `FilterExpressionBuilder.eq("kb_id", kbId)` 过滤（不拼字符串）
- [ ] 配置 `SearchConfig`（topK 默认 5，similarityThreshold 默认 0.7）

---

## 阶段三交付检查点

- [ ] 知识库上传文档后，RAG 检索结果能注入对话
