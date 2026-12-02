package com.ainativeerp.service.tool;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.ainativeerp.config.AiProperties;
import com.ainativeerp.model.tool.RiskLevel;
import com.ainativeerp.model.tool.ToolDefinition;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * 工具目录。S1 只登记 5 个只读工具，名称、描述、分类、风险、权限与 .NET Program.cs 一致。
 * 目录由代码定义，不做数据库化；重复登记同名工具按 .NET 语义覆盖。
 */
@Component
@Profile("postgres & sales-pilot")
public class ToolRegistry {

    private final Map<String, ToolDefinition> tools = new LinkedHashMap<>();

    public ToolRegistry() {
        register(new ToolDefinition(
                "query_data",
                "查询常用数据",
                "Data",
                RiskLevel.LOW,
                false,
                List.of("Report.Generate"),
                ""));
        register(new ToolDefinition(
                "query_customer",
                "查询客户信息（客户资料、搜索客户）",
                "Sales",
                RiskLevel.LOW,
                false,
                List.of("Sales.Customer.Read"),
                ""));
        register(new ToolDefinition(
                "query_sales_order",
                "查询销售订单列表，支持最近N笔、客户、日期、状态过滤；用户问最近/最新/明细/订单列表时优先使用",
                "Sales",
                RiskLevel.LOW,
                false,
                List.of("Sales.Order.Read"),
                ""));
        register(new ToolDefinition(
                "query_inventory",
                "查询库存数据，包括全部库存、指定产品和低库存预警",
                "Inventory",
                RiskLevel.LOW,
                false,
                List.of("Inventory.Read"),
                ""));
        register(new ToolDefinition(
                "query_purchase_order",
                "查询采购订单列表（按供应商、日期筛选）",
                "Purchase",
                RiskLevel.LOW,
                false,
                List.of("Purchase.Order.Read"),
                ""));
    }

    @Autowired
    public ToolRegistry(AiProperties aiProperties) {
        this();
        if (!aiProperties.getQdrant().getKnowledgeCollection().isBlank()) {
            register(new ToolDefinition("query_knowledge", "检索制度、操作手册和知识文档，返回来源标题和片段",
                    "Knowledge", RiskLevel.LOW, false, List.of("Knowledge.Read"), ""));
        }
    }

    public void register(ToolDefinition tool) {
        if (tool == null || tool.name() == null || tool.name().isBlank()) {
            throw new IllegalArgumentException("工具名称不能为空");
        }
        tools.put(tool.name(), tool);
    }

    public ToolDefinition get(String toolName) {
        return toolName == null ? null : tools.get(toolName);
    }

    public Collection<ToolDefinition> getAll() {
        return List.copyOf(tools.values());
    }

    public boolean has(String toolName) {
        return toolName != null && tools.containsKey(toolName);
    }
}
