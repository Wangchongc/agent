# 阶段三：知识库 RAG — 技术规格

**阶段**：三  
**任务范围**：T-15 ～ T-17  
**估时**：约 1 周

---

## T-15 知识库数据模型 & API

**优先级**：P0

### 实体

#### `KnowledgeBaseDO`

| 字段 | 类型 | 说明 |
|------|------|------|
| `id` | Long | 主键 |
| `name` | String | 知识库名称 |
| `description` | String | 描述 |
| `docCount` | Integer | 文档数量 |
| `chunkCount` | Integer | 切片数量 |
| `createdAt` | LocalDateTime | 创建时间 |

#### `AgentKbRelDO`

| 字段 | 类型 | 说明 |
|------|------|------|
| `agentId` | Long | Agent ID |
| `kbId` | Long | 知识库 ID |

### 接口定义

```
POST   /v1/knowledge-bases          创建知识库
GET    /v1/knowledge-bases          查询列表
DELETE /v1/knowledge-bases/{id}     删除知识库（同时清除向量数据）
```

### Agent 绑定知识库

在 `PUT /v1/agents/{id}` 请求体中新增 `kbIds: [1, 2]` 字段，更新时写入 `agent_kb_rel`。

绑定变更后调用：
```java
chatClientFactory.invalidateCache(agentId);
```

### 删除知识库

```java
void deleteKnowledgeBase(Long kbId) {
    vectorStoreRegistry.remove(kbId);   // 清除向量数据
    kbMapper.deleteById(kbId);
    agentKbRelMapper.deleteByKbId(kbId);
}
```

---

## T-16 文档解析与向量化

**优先级**：P0  
**依赖**：T-07（`text-embedding-v3` 已注册）

### `DocumentParser`

```java
public class DocumentParser {
    List<Document> parse(MultipartFile file) {
        // 按后缀路由：
        // .pdf  → PagePdfDocumentReader
        // .md   → MarkdownDocumentReader
        // .txt  → TextReader
    }
}
```

### 文本切分

```java
TokenTextSplitter splitter = new TokenTextSplitter(
    512,   // chunkSize
    128,   // overlap
    ...
);
```

### `VectorStoreRegistry`

```java
public class VectorStoreRegistry {
    VectorStore getOrCreate(Long kbId);
    void remove(Long kbId);
    // 开发环境：SimpleVectorStore
    // 生产环境：MilvusVectorStore（通过 profile 切换）
}
```

### `KnowledgeBaseService.importDocument()`

```java
@Async("knowledgeBaseExecutor")   // coreSize=2, maxSize=4
CompletableFuture<String> importDocument(Long kbId, MultipartFile file) {
    // 1. parse → List<Document>
    // 2. 为每个 Document 打 metadata：kb_id、source、import_time
    // 3. vectorStore.add(documents)
    // 4. 更新 knowledge_base 表的 docCount、chunkCount
    // 返回任务 ID
}
```

### 接口定义

```
POST /v1/knowledge-bases/{id}/documents   上传文档（异步处理，返回 taskId）
```

Response（202）：
```json
{ "taskId": "uuid", "status": "PROCESSING" }
```

---

## T-17 RAG 检索接口 & Advisor 集成

**优先级**：P0

### 接口定义

```
GET /v1/knowledge-bases/{id}/search?query={text}&topK=5
```

Response：
```json
[
  {
    "content": "文档片段内容",
    "score": 0.92,
    "metadata": { "source": "file.pdf", "kb_id": 1 }
  }
]
```

### `QuestionAnswerAdvisor` 集成

在 `AdvisorChainBuilder` 中，当 `agentConfig.hasKnowledgeBase()` 时加入：

```java
// 安全过滤：使用 FilterExpressionBuilder，不拼字符串
FilterExpressionBuilder filter = new FilterExpressionBuilder();
SearchRequest searchRequest = SearchRequest.defaults()
    .withTopK(config.getTopK())                         // 默认 5
    .withSimilarityThreshold(config.getThreshold())     // 默认 0.7
    .withFilterExpression(filter.eq("kb_id", kbId).build());

advisors.add(new QuestionAnswerAdvisor(vectorStore, searchRequest));
```

### `SearchConfig`

```java
public record SearchConfig(
    int topK,                   // default 5
    double similarityThreshold  // default 0.7
) {}
```

---

## 阶段三交付检查点

- [ ] 知识库 CRUD 接口可用
- [ ] 上传 PDF / Markdown / TXT 文档后向量化入库
- [ ] RAG 检索接口返回 Top-K 相似结果及相似度分
- [ ] 绑定知识库的 Agent 对话时，检索结果自动注入上下文
