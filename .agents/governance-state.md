# My AI ERP 治理初始化记录

- 2026-11-26 初始化 `D:/Study/重点项目/AI/AiNativeERP/my-ai-erp`，Git 根在上一层 AiNativeERP。
- 初始分支为 `master`，HEAD 为 `a6bc7aa`。子项目整体未跟踪，主仓库已有独立未提交改动。
- 前端使用 Umi 4.7、React 18、TypeScript、Ant Design 5、Vite 和 pnpm。Java 试点使用 Java 21、Spring Boot 3.5、Maven、MyBatis-Plus 和 SQL Server。主仓库 .NET 提供现行业务接口和 SSE。
- 现有入口包括主仓库的 `AGENTS.md` 和 `repowiki.md`，以及本项目各层 README 和 `docs/delivery/`。

| 阶段 | 本次产出 |
| --- | --- |
| 项目发现 | 核对根目录、源代码入口、构建文件、契约、验收文档和 Git 状态。 |
| 规则入口与架构 | [项目 AGENTS](../AGENTS.md)、[架构索引](repowiki.md)、[交接记录](handoff.md)。 |
| 技术规则 | [React](rules/react-frontend.mdc)、[Spring](rules/spring-layer.mdc)、[接口](rules/api-contract.mdc)。 |
| 交付技能 | [需求](skills/prd-to-design/SKILL.md)、[接口](skills/api-docs-to-contract/SKILL.md)、[原型](skills/prototype-to-ui/SKILL.md)、[前端](skills/react-page-implementation/SKILL.md)、[后端](skills/api-backend-delivery/SKILL.md)。 |
| 交接与验收 | [产物交接规则](rules/artifact-handoff.mdc)、[联调验收技能](skills/integration-acceptance/SKILL.md)。 |

需求、契约、原型和报告延续 [现有交付目录](../docs/delivery/java-react-refactor/README.md)。真实后端联调、数据对照与生产切换按任务分别记录验收结果。
