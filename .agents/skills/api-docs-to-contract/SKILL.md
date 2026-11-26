---
name: api-docs-to-contract
description: "核对 OpenAPI、Apifox 或接口文档，形成 My AI ERP 可用的接口契约。"
---

# 接口文档转契约

1. 用 [接口规则](../../rules/api-contract.mdc) 确定目标服务、场景、版本和证据来源，核对服务端与实际消费者。
2. 在同一交付目录补充 OpenAPI 或 `api-contract.md`，记录方法、路径、认证、字段、空值、状态码、失败响应及适用的 SSE 事件与终止规则。
3. 给出影响的调用方与待确认差异，Lead 确认后向前后端与 QA 交付。
