package com.ainativeerp.controller.inventory;

import java.io.IOException;

import com.ainativeerp.controller.sales.SalesSnapshotController;
import com.ainativeerp.exception.InventoryFailures;
import com.ainativeerp.security.PilotSubject;
import com.ainativeerp.service.inventory.InventoryService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 仓库写入、库存流水详情、库存移动和盘点。
 * 仓库 GET 和库存流水列表 GET 仍由原来的只读接口承接。
 */
@Controller
@Profile("postgres & sales-pilot & master-data-pilot")
public class InventoryController {

    private final InventoryService inventory;
    private final ObjectMapper objectMapper;

    public InventoryController(InventoryService inventory, ObjectMapper objectMapper) {
        this.inventory = inventory;
        this.objectMapper = objectMapper;
    }

    @PostMapping("/api/Warehouse")
    void createWarehouse(JwtAuthenticationToken authentication, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, inventory.createWarehouse(subject.username(), subject.tenantId(), body(request)));
    }

    @PutMapping("/api/Warehouse/{id}")
    void updateWarehouse(
            JwtAuthenticationToken authentication, @PathVariable String id, HttpServletRequest request,
            HttpServletResponse response) throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, inventory.updateWarehouse(subject.username(), subject.tenantId(), id, body(request)));
    }

    @DeleteMapping("/api/Warehouse/{id}")
    void deleteWarehouse(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, inventory.deleteWarehouse(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/InventoryTransaction")
    void createTransaction(
            JwtAuthenticationToken authentication, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, inventory.createTransaction(subject.username(), subject.tenantId(), body(request)));
    }

    @GetMapping("/api/InventoryTransaction/{id}")
    void transaction(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, inventory.transaction(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/InventoryMovement")
    void createMovement(JwtAuthenticationToken authentication, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, inventory.createMovement(subject.username(), subject.tenantId(), body(request)));
    }

    @GetMapping("/api/InventoryMovement")
    void movements(
            JwtAuthenticationToken authentication,
            @RequestParam(required = false) String fromWarehouseId,
            @RequestParam(required = false) String toWarehouseId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String pageIndex,
            @RequestParam(required = false) String pageSize,
            HttpServletResponse response) throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, inventory.movements(
                subject.username(), subject.tenantId(), fromWarehouseId, toWarehouseId, status, pageIndex, pageSize));
    }

    @GetMapping("/api/InventoryMovement/{id}")
    void movement(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, inventory.movement(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/InventoryMovement/{id}/ship")
    void shipMovement(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, inventory.shipMovement(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/InventoryMovement/{id}/complete")
    void completeMovement(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, inventory.completeMovement(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/InventoryMovement/{id}/cancel")
    void cancelMovement(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, inventory.cancelMovement(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/InventoryCount")
    void createCount(JwtAuthenticationToken authentication, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, inventory.createCount(subject.username(), subject.tenantId(), body(request)));
    }

    @GetMapping("/api/InventoryCount")
    void counts(
            JwtAuthenticationToken authentication,
            @RequestParam(required = false) String warehouseId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String pageIndex,
            @RequestParam(required = false) String pageSize,
            HttpServletResponse response) throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, inventory.counts(
                subject.username(), subject.tenantId(), warehouseId, status, pageIndex, pageSize));
    }

    @GetMapping("/api/InventoryCount/{id}")
    void count(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, inventory.count(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/InventoryCount/{id}/start")
    void startCount(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, inventory.startCount(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/InventoryCount/{id}/complete")
    void completeCount(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, inventory.completeCount(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/InventoryCount/{id}/approve")
    void approveCount(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, inventory.approveCount(subject.username(), subject.tenantId(), id));
    }

    private static PilotSubject subject(JwtAuthenticationToken authentication) {
        return PilotSubject.from(authentication.getToken());
    }

    private JsonNode body(HttpServletRequest request) throws IOException {
        byte[] raw = request.getInputStream().readAllBytes();
        if (raw.length == 0) {
            return objectMapper.createObjectNode();
        }
        try {
            JsonNode node = objectMapper.readTree(raw);
            if (node == null || node.isNull()) {
                return objectMapper.createObjectNode();
            }
            if (!node.isObject()) {
                throw new InventoryFailures.BadRequest("请求体必须是 JSON 对象");
            }
            return node;
        } catch (InventoryFailures.BadRequest ex) {
            throw ex;
        } catch (Exception ex) {
            throw new InventoryFailures.BadRequest("请求体不是有效的 JSON");
        }
    }

    private void write(HttpServletResponse response, Object body) throws IOException {
        SalesSnapshotController.writeJson(response, 200, objectMapper.writeValueAsBytes(body));
    }
}
