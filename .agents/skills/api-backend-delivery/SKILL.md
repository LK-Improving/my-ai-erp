---
name: api-backend-delivery
description: "在 My AI ERP 的 Spring 后端按契约交付并验证已确认的只读接口，以及财务、人力、生产、采购、库存写入，审计查询，导入导出和履约确认。"
---

# Java 后端交付

1. 阅读 [Spring 规则](../../rules/spring-layer.mdc) 与 [接口规则](../../rules/api-contract.mdc)，确认目标环境、授权范围、契约与测试场景。
2. 对照控制器、安全配置、服务和查询层实施，覆盖正常、鉴权失败、租户隔离、金额精度及错误映射。数据协议、写入或切换交 Lead 确认后执行。
3. 运行定向 Maven 测试或 `verify`，交付路径、执行结果、环境边界和试点未覆盖事项。
