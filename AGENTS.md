# My AI ERP 项目指引

从本目录的 [架构索引](.agents/repowiki.md) 定位入口和测试。涉及主仓库的 .NET、旧前端或部署时，继续查阅 [AiNativeERP 架构索引](../repowiki.md) 的对应部分。保留工作区已有改动，按本次任务的写入范围操作。

## 任务交接

接手已有任务或在新会话继续项目时，先读取 [`.agents/handoff.md`](.agents/handoff.md)，核对当前分支、未提交改动和最近的验收记录，再确认下一步。
首次开展任务且交接文件不存在时，按当前需求开始。

Lead 在阶段结束、暂停或移交时更新交接记录，写明已确认的决定、未完成事项、验证结果和下一步。

## 按任务读取

| 任务 | 项目规则或技能 |
| --- | --- |
| 前端代码、路由、构建配置、测试配置或依赖 | [React 前端规则](.agents/rules/react-frontend.mdc)、[前端实现](.agents/skills/react-page-implementation/SKILL.md) |
| Java 源码、配置、测试或 Maven 依赖 | [Spring 后端规则](.agents/rules/spring-layer.mdc)、[后端交付](.agents/skills/api-backend-delivery/SKILL.md) |
| HTTP、Bearer、SSE 或试点契约 | [接口规则](.agents/rules/api-contract.mdc)、[接口文档转契约](.agents/skills/api-docs-to-contract/SKILL.md) |
| 需求整理、原型或界面规格 | [需求到设计](.agents/skills/prd-to-design/SKILL.md)、[原型到规格](.agents/skills/prototype-to-ui/SKILL.md) |
| 跨角色交付、联调或验收 | [产物交接规则](.agents/rules/artifact-handoff.mdc)、[联调验收](.agents/skills/integration-acceptance/SKILL.md) |

涉及意图路由、工具、RAG 或审批时，读主仓库 [AI 治理约束](../docs/zh/ai-governance.md)。涉及模块边界、入口或启动配置时，同步维护本项目架构索引，并核对主仓库索引中的相关条目。验收记录说明实际运行的命令、环境、结果和未验证项。
