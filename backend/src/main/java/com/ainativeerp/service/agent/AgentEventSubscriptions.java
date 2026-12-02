package com.ainativeerp.service.agent;

import java.util.List;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * 预定义事件订阅，对齐 .NET AgentEventSubscriptions.RegisterAll。
 */
@Component
@Profile("postgres & sales-pilot")
public class AgentEventSubscriptions {

    public static final List<String> DEFAULT_EVENTS = List.of(
            "stock_alert",
            "order_approved",
            "payment_overdue",
            "production_completed",
            "approval_created");

    private static final Logger log = LoggerFactory.getLogger(AgentEventSubscriptions.class);

    private final AgentEventBus eventBus;

    public AgentEventSubscriptions(AgentEventBus eventBus) {
        this.eventBus = eventBus;
    }

    @PostConstruct
    public void registerAll() {
        eventBus.subscribe("stock_alert", evt -> log.info(
                "[EventSub] Stock alert: Product={}, Quantity={}",
                evt.data().get("productCode"),
                evt.data().get("currentQuantity")));

        eventBus.subscribe("order_approved", evt -> log.info(
                "[EventSub] Order approved: OrderNo={}, Type={}",
                evt.data().get("orderNo"),
                evt.data().get("orderType")));

        eventBus.subscribe("payment_overdue", evt -> log.info(
                "[EventSub] Payment overdue: InvoiceNo={}, Amount={}",
                evt.data().get("invoiceNo"),
                evt.data().get("amount")));

        eventBus.subscribe("production_completed", evt -> log.info(
                "[EventSub] Production completed: OrderNo={}",
                evt.data().get("orderNo")));

        eventBus.subscribe("approval_created", evt -> log.info(
                "[EventSub] Approval created: ToolName={}, ApprovalId={}",
                evt.data().get("toolName"),
                evt.data().get("approvalId")));

        log.info("[EventSub] All event subscriptions registered");
    }
}
