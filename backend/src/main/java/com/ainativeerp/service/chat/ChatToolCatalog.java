package com.ainativeerp.service.chat;

import java.util.List;
import java.util.Map;

import com.ainativeerp.model.tool.RiskLevel;
import com.ainativeerp.model.tool.ToolDefinition;
import com.ainativeerp.service.approval.PurchaseDraftService;
import com.ainativeerp.service.approval.SalesDraftService;
import com.ainativeerp.service.tool.ToolRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import java.util.stream.Stream;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.DefaultToolDefinition;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * 交给模型的工具定义。名称和描述取 S1 的 ToolRegistry，入参 schema 是 OpenAI function 格式的 JSON。
 * 只声明 5 个只读工具；真正执行由 ToolExecutionRuntime 完成，这里的 callback 不会被直接调用。
 */
@Component
@Profile("postgres & sales-pilot")
public class ChatToolCatalog {

    private static final ToolDefinition SALES_DRAFT = new ToolDefinition(SalesDraftService.TOOL,
            "根据用户明确确认的客户 UUID、商品 UUID、数量和两位小数单价直接生成销售草稿提案（服务端校验主数据，无需先查库存），绝不直接创建或提交订单",
            "Sales", RiskLevel.HIGH, true, List.of("Sales.Order.Create"), "");

    private static final ToolDefinition PURCHASE_DRAFT = new ToolDefinition(PurchaseDraftService.TOOL,
            "根据用户明确确认的供应商 UUID、商品 UUID、数量和两位小数单价直接生成采购草稿提案（服务端校验主数据，无需先查库存），绝不直接创建或提交采购订单",
            "Purchase", RiskLevel.HIGH, true, List.of("Purchase.Order.Create"), "");

    private static final String EMPTY_SCHEMA = "{\"type\":\"object\",\"properties\":{}}";

    private static final Map<String, String> SCHEMAS = Map.of(
            "query_data", """
                    {"type":"object","properties":{
                      "queryType":{"type":"string","description":"查询类型：客户/销售/产品/供应商/订单"},
                      "entity":{"type":"string","description":"queryType 的别名"},
                      "filter":{"type":"string","description":"过滤条件，例如客户名称"}}}""",
            "query_customer", """
                    {"type":"object","properties":{
                      "customerId":{"type":"string","description":"客户 ID"},
                      "customerName":{"type":"string","description":"客户名称，模糊匹配"},
                      "filter":{"type":"string","description":"附加过滤条件"}}}""",
            "query_sales_order", """
                    {"type":"object","properties":{
                      "customerId":{"type":"string","description":"客户 ID"},
                      "customerName":{"type":"string","description":"客户名称，模糊匹配"},
                      "status":{"type":"string","description":"状态：草稿/待审批/已审批/处理中/已发货/已送达/已完成/已取消/已驳回，或对应整数"},
                      "startDate":{"type":"string","description":"开始日期，yyyy-MM-dd"},
                      "endDate":{"type":"string","description":"结束日期，yyyy-MM-dd，含当天"},
                      "limit":{"type":"integer","description":"返回条数上限，默认 20，最大 100"}}}""",
            "query_inventory", """
                    {"type":"object","properties":{
                      "productId":{"type":"string","description":"产品 ID"},
                      "warehouseId":{"type":"string","description":"仓库 ID"},
                      "lowStockOnly":{"type":"boolean","description":"只看低于安全库存的产品"}}}""",
            "query_knowledge", """
                    {"type":"object","required":["query"],"additionalProperties":false,"properties":{
                      "query":{"type":"string","maxLength":1000,"description":"制度或操作手册的问题，不用于实时业务查询"},
                      "topK":{"type":"integer","minimum":1,"maximum":5,"description":"返回片段数，默认 3"}}}""",
            SalesDraftService.TOOL, """
                    {"type":"object","required":["customerId","items"],"additionalProperties":false,"properties":{
                      "customerId":{"type":"string","format":"uuid"},"items":{"type":"array","minItems":1,"maxItems":20,
                        "items":{"type":"object","required":["productId","quantity","unitPrice"],"additionalProperties":false,
                          "properties":{"productId":{"type":"string","format":"uuid"},"quantity":{"type":"integer","minimum":1,"maximum":10000},
                            "unitPrice":{"type":"string","description":"用户明确提供的正数单价，固定两位小数"}}}}}}""",
            PurchaseDraftService.TOOL, """
                    {"type":"object","required":["supplierId","items"],"additionalProperties":false,"properties":{
                      "supplierId":{"type":"string","format":"uuid"},"items":{"type":"array","minItems":1,"maxItems":20,
                        "items":{"type":"object","required":["productId","quantity","unitPrice"],"additionalProperties":false,
                          "properties":{"productId":{"type":"string","format":"uuid"},"quantity":{"type":"integer","minimum":1,"maximum":10000},
                            "unitPrice":{"type":"string","description":"用户明确提供的正数单价，固定两位小数"}}}}}}""",
            "query_purchase_order", """
                    {"type":"object","properties":{
                      "supplierId":{"type":"string","description":"供应商 ID"},
                      "supplierName":{"type":"string","description":"供应商名称，模糊匹配"},
                      "status":{"type":"string","description":"状态：草稿/待审批/已审批/部分收货/全部收货/已关闭/已取消，或对应整数"},
                      "startDate":{"type":"string","description":"开始日期，yyyy-MM-dd"},
                      "endDate":{"type":"string","description":"结束日期，yyyy-MM-dd，含当天"},
                      "limit":{"type":"integer","description":"返回条数上限，默认 20，最大 100"}}}""");

    private final List<ToolCallback> callbacks;

    public ChatToolCatalog(ToolRegistry registry) {
        this(registry, false, false);
    }

    @Autowired
    public ChatToolCatalog(
            ToolRegistry registry,
            ObjectProvider<SalesDraftService> drafts,
            ObjectProvider<PurchaseDraftService> purchaseDrafts) {
        this(registry, drafts.getIfAvailable() != null, purchaseDrafts.getIfAvailable() != null);
    }

    private ChatToolCatalog(ToolRegistry registry, boolean salesDraftPilot, boolean purchaseDraftPilot) {
        Stream<ToolDefinition> tools = registry.getAll().stream();
        if (salesDraftPilot) tools = Stream.concat(tools, Stream.of(SALES_DRAFT));
        if (purchaseDraftPilot) tools = Stream.concat(tools, Stream.of(PURCHASE_DRAFT));
        this.callbacks = tools.map(ChatToolCatalog::toCallback).toList();
    }

    public List<ToolCallback> callbacks() {
        return callbacks;
    }

    private static ToolCallback toCallback(com.ainativeerp.model.tool.ToolDefinition tool) {
        org.springframework.ai.tool.definition.ToolDefinition definition = DefaultToolDefinition.builder()
                .name(tool.name())
                .description(tool.description())
                .inputSchema(SCHEMAS.getOrDefault(tool.name(), EMPTY_SCHEMA))
                .build();
        return new ToolCallback() {
            @Override
            public org.springframework.ai.tool.definition.ToolDefinition getToolDefinition() {
                return definition;
            }

            @Override
            public String call(String toolInput) {
                return "工具由聊天运行时执行，不应直接调用: " + tool.name();
            }
        };
    }
}
