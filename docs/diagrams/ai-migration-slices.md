# AI 能力 Java 迁移：切片依赖图

聊天、Agent 事件/追踪、知识库、工具网关的渐进迁移。S0–S5 为本轮实施，S6/S7 延后。
模型配置沿用 .NET 同名环境变量，不改 .NET 代码；新 AI 接口强制 JWT；事件与追踪先内存实现。

```mermaid
flowchart TD
    S0["S0 模型配置对齐与冒烟<br/>配置绑定 · 启动校验 · chat/health"]
    S1["S1 只读工具运行时骨架<br/>5 工具 · 权限守卫 · tools 清单"]
    S2["S2 聊天最小闭环<br/>send / history / conversations<br/>function calling 调只读工具"]
    S3["S3 聊天 SSE<br/>meta → content → done<br/>异常 error · 支持取消"]
    S4["S4 Agent 事件与追踪<br/>AgentEvent / AgentTrace<br/>内存上限 100 / 200"]
    S5["S5 工具网关 execute<br/>仅只读工具 · JWT 身份<br/>租户不可被参数覆盖"]
    S6["S6 知识库（延后）<br/>Embedding + Qdrant"]
    S7["S7 写工具 + 审批执行<br/>单独立项 · 需写入归属签认"]

    S0 --> S1
    S0 --> S2
    S1 --> S2
    S2 --> S3
    S2 --> S4
    S1 --> S4
    S1 --> S5
    S0 -.-> S6
    S1 -.-> S7
    S5 -.-> S7

    classDef found fill:#dbe9f7,stroke:#1f4e79,stroke-width:2px,color:#123a5c;
    classDef batch fill:#dff2e6,stroke:#2f6b4f,stroke-width:2px,color:#1e4d37;
    classDef later fill:#f1f1f1,stroke:#7b7b7b,stroke-width:2px,stroke-dasharray:6 4,color:#4b4b4b;
    class S0,S1 found;
    class S2,S3,S4,S5 batch;
    class S6,S7 later;
```

> 图例：蓝色为地基，绿色为本轮，灰色虚线为延后/另立项；实线为依赖或调用，虚线为延后关系。
> GitHub、VS Code、Typora、语雀等支持 Mermaid 的查看器会直接渲染；纯文本编辑器看到的是代码块。

## 纯文本版（无 Mermaid 渲染时）

```text
S0 模型配置对齐与冒烟
├─→ S1 只读工具运行时骨架
│   ├─→ S2 聊天最小闭环 ─→ S3 聊天 SSE
│   │                    └─→ S4 Agent 事件与追踪
│   ├─→ S5 工具网关 execute
│   │                    └─⇢ S7 写工具 + 审批执行（延后）
│   └─⇢ S6 知识库（延后）
└─→ S2 聊天最小闭环
```

## 依赖清单

| 切片 | 依赖 | 关系 |
| --- | --- | --- |
| S0 模型配置对齐与冒烟 | 无 | 地基 |
| S1 只读工具运行时骨架 | S0 | 先有等价配置，工具运行时才有意义 |
| S2 聊天最小闭环 | S0、S1 | 用模型出口，并经 S1 执行只读工具 |
| S3 聊天 SSE | S2 | 复用同一编排与会话持久化 |
| S4 Agent 事件与追踪 | S2、S1 | 在聊天和工具执行处埋点 |
| S5 工具网关 execute | S1 | 复用同一注册表、权限和执行运行时 |
| S6 知识库（延后） | S0 | 先读通 Embedding/Qdrant 配置 |
| S7 写工具 + 审批执行（单独立项） | S1、S5 | 需单独的写入归属签认 |

## 范围说明

- **本轮**：S0–S5。
- **延后**：S6 知识库。
- **单独立项**：S7 写工具与审批后执行。
