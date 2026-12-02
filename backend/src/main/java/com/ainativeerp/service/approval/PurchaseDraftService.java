package com.ainativeerp.service.approval;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.ainativeerp.mapper.approval.PurchaseDraftMapper;
import com.ainativeerp.model.tool.ToolIdentity;
import com.ainativeerp.security.SalesPilotAllowList;
import com.ainativeerp.service.purchase.PurchaseService;
import com.ainativeerp.service.tool.ToolPermissionGuard;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Profile("postgres & sales-pilot & master-data-pilot & purchase-draft-pilot")
public class PurchaseDraftService {
    public static final String TOOL = "create_purchase_order";
    private static final List<String> CREATE = List.of("Purchase.Order.Create");
    private static final List<String> APPROVE = List.of("Workflow.Approve", "Purchase.Order.Approve");

    private final PurchaseDraftMapper drafts;
    private final PurchaseService purchases;
    private final SalesPilotAllowList allowList;
    private final ToolPermissionGuard permissions;
    private final ObjectMapper json;

    public PurchaseDraftService(
            PurchaseDraftMapper drafts,
            PurchaseService purchases,
            SalesPilotAllowList allowList,
            ToolPermissionGuard permissions,
            ObjectMapper json) {
        this.drafts = drafts;
        this.purchases = purchases;
        this.allowList = allowList;
        this.permissions = permissions;
        this.json = json;
    }

    public record Item(String productId, String productName, String unit, int quantity, String unitPrice) {}
    public record Payload(String supplierId, String supplierName, List<Item> items) {}
    public record View(String id, String requester, Payload payload, String status, String orderId,
                       String orderNumber, boolean canConfirm, boolean canDecide) {}

    @Transactional
    public String propose(ToolIdentity actor, Map<String, Object> parameters) {
        ToolIdentity current = current(actor);
        require(actor, current, CREATE);
        String requestId = actor.chatRequestId();
        if (requestId == null || !requestId.matches("[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")
                || "00000000-0000-0000-0000-000000000000".equals(requestId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "当前聊天请求缺少有效的 requestId，无法创建采购提案");
        }
        String existing = drafts.findByChatRequest(actor.tenantId(), actor.userId(), requestId);
        if (existing != null) return existing;
        if (parameters == null || !parameters.keySet().equals(Set.of("supplierId", "items"))
                || !(parameters.get("items") instanceof List<?> rows) || rows.isEmpty() || rows.size() > 20) {
            throw badInput();
        }
        String supplierId = inputId(parameters.get("supplierId"));
        String supplier = drafts.supplier(supplierId);
        if (supplier == null) throw unavailableReference();
        List<Item> items = new ArrayList<>();
        for (Object row : rows) {
            if (!(row instanceof Map<?, ?> item) || !item.keySet().equals(Set.of("productId", "quantity", "unitPrice"))
                    || !(item.get("quantity") instanceof Integer quantity) || quantity < 1 || quantity > 10000
                    || !(item.get("unitPrice") instanceof String price) || !price.matches("(?:0|[1-9][0-9]{0,7})\\.[0-9]{2}")
                    || "0.00".equals(price)) {
                throw badInput();
            }
            String productId = inputId(item.get("productId"));
            var product = drafts.product(actor.tenantId(), productId);
            if (product == null) throw unavailableReference();
            items.add(new Item(productId, product.name(), product.unit(), quantity, price));
        }
        return drafts.insertOrReuse(actor.tenantId(), UUID.randomUUID().toString(), actor.userId(), requestId,
                encode(new Payload(supplierId, supplier, List.copyOf(items))));
    }

    @Transactional
    public List<View> list(ToolIdentity actor) {
        ToolIdentity current = current(actor);
        return drafts.list(actor.tenantId(), actor.userId(), permitted(actor, current, APPROVE)).stream()
                .map(row -> view(row, actor, current)).toList();
    }

    @Transactional
    public View confirm(ToolIdentity actor, String id) {
        ToolIdentity current = current(actor);
        require(actor, current, CREATE);
        var row = lock(actor, id);
        if (!actor.userId().equals(row.requester())) throw notFound();
        if ("pending".equals(row.status()) || "executed".equals(row.status())) return view(row, actor, current);
        if (drafts.confirm(actor.tenantId(), id) != 1) throw conflict("采购提案已过期或不能确认");
        return view(drafts.read(actor.tenantId(), id), actor, current);
    }

    @Transactional
    public View decide(ToolIdentity actor, String id, boolean approve) {
        ToolIdentity current = current(actor);
        require(actor, current, APPROVE);
        var row = lock(actor, id);
        if ("proposed".equals(row.rawStatus())) throw notFound();
        if (actor.userId().equalsIgnoreCase(row.requester())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "不能审批自己的采购草稿提案");
        }
        String target = approve ? "executed" : "rejected";
        if (target.equals(row.status())) return view(row, actor, current);
        if (!"pending".equals(row.status())) throw conflict("采购提案已过期或不在待审批状态");
        String orderId = null;
        String number = null;
        if (approve) {
            String role = drafts.accountRole(actor.tenantId(), row.requester());
            if (role == null || !allowList.permits(row.requester(), actor.tenantId())
                    || !permissions.hasExplicitPermissions(new ToolIdentity(row.requester(), actor.tenantId(), role, List.of()), CREATE)) {
                throw conflict("申请人已无创建采购订单权限");
            }
            Payload payload = decode(row.payload());
            if (drafts.supplier(payload.supplierId()) == null) throw unavailableReference();
            BigDecimal total = BigDecimal.ZERO;
            for (Item item : payload.items()) {
                var product = drafts.product(actor.tenantId(), item.productId());
                if (product == null) throw unavailableReference();
                if (!java.util.Objects.equals(item.unit(), product.unit())) {
                    throw conflict("商品计量单位已变更，请重新生成并确认采购草稿提案");
                }
                total = total.add(new BigDecimal(item.unitPrice()).multiply(BigDecimal.valueOf(item.quantity())));
            }
            JsonNode body = json.valueToTree(Map.of(
                    "supplierId", payload.supplierId(),
                    "totalAmount", total.setScale(2, RoundingMode.HALF_UP),
                    "items", payload.items()));
            JsonNode created = purchases.createPurchaseOrder(row.requester(), actor.tenantId(), body).data();
            orderId = created.get("id").asText();
            number = created.get("orderNo").asText();
        }
        if (drafts.decide(actor.tenantId(), id, actor.userId(), target, orderId, number) != 1) {
            throw conflict("采购提案已过期或不能审批，本次未创建订单");
        }
        return view(drafts.read(actor.tenantId(), id), actor, current);
    }

    private PurchaseDraftMapper.Row lock(ToolIdentity actor, String id) {
        var row = drafts.lock(actor.tenantId(), id);
        if (row == null) throw notFound();
        return row;
    }

    private ToolIdentity current(ToolIdentity actor) {
        if (actor == null || !allowList.permits(actor.userId(), actor.tenantId())
                || actor.tenantId() == null || !actor.tenantId().matches("[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")
                || "00000000-0000-0000-0000-000000000000".equals(actor.tenantId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "无权访问采购草稿试点");
        }
        String role = drafts.accountRole(actor.tenantId(), actor.userId());
        if (role == null) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "需要有效的 Java 登录账号");
        return new ToolIdentity(actor.userId(), actor.tenantId(), role, List.of());
    }

    private boolean permitted(ToolIdentity actor, ToolIdentity current, List<String> needed) {
        return permissions.hasExplicitPermissions(actor, needed) && permissions.hasExplicitPermissions(current, needed);
    }

    private void require(ToolIdentity actor, ToolIdentity current, List<String> needed) {
        if (!permitted(actor, current, needed)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "缺少采购草稿操作权限");
    }

    private View view(PurchaseDraftMapper.Row row, ToolIdentity actor, ToolIdentity current) {
        return new View(row.id(), row.requester(), decode(row.payload()), row.status(), row.orderId(), row.orderNumber(),
                "proposed".equals(row.status()) && actor.userId().equals(row.requester()) && permitted(actor, current, CREATE),
                "pending".equals(row.status()) && !actor.userId().equalsIgnoreCase(row.requester()) && permitted(actor, current, APPROVE));
    }

    private String encode(Payload payload) {
        try { return json.writeValueAsString(payload); }
        catch (JsonProcessingException ex) { throw new IllegalStateException(ex); }
    }

    private Payload decode(String payload) {
        try { return json.readValue(payload, Payload.class); }
        catch (JsonProcessingException ex) { throw new IllegalStateException(ex); }
    }

    private static String inputId(Object input) {
        if (!(input instanceof String id) || !id.matches("[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")) throw badInput();
        return UUID.fromString(id).toString();
    }

    private static ResponseStatusException badInput() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "需要供应商和 1–20 条有效商品，数量为整数，单价为大于零的两位小数字符串");
    }

    private static ResponseStatusException unavailableReference() {
        return conflict("找不到指定供应商或当前租户有效商品");
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "采购草稿提案不存在");
    }
}
