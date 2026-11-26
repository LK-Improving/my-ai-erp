---
name: integration-acceptance
description: "按需求、接口和原型核对 My AI ERP 的联调、回归与试点验收结果。"
---

# 联调验收

1. 按 [产物交接规则](../../rules/artifact-handoff.mdc) 取得需求、契约、原型和当前实现。确认适用环境及实际请求上游。
2. 根据任务验证主路径、空态、错误、权限、取消、金额精度、视觉和回切。涉及 Java 只读试点时沿用 [隔离验证入口](../../../docs/delivery/java-react-refactor/README.md)。
3. 在任务交付目录维护验收报告，列需求编号、命令、环境、结果、证据、缺陷和复验结论。明确模拟结果、真实结果和未验证项，请 Lead 更新交接记录。
