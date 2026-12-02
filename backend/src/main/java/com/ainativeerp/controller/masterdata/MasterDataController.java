package com.ainativeerp.controller.masterdata;

import java.io.IOException;
import java.util.function.Supplier;

import com.ainativeerp.model.masterdata.vo.MasterDataResponse;
import com.ainativeerp.security.PilotSubject;
import com.ainativeerp.service.masterdata.CustomerCommandService;
import com.ainativeerp.service.masterdata.MasterDataFailures;
import com.ainativeerp.service.masterdata.MasterDataService;
import com.ainativeerp.service.masterdata.ProductCommandService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
@Profile("postgres & sales-pilot & master-data-pilot")
public class MasterDataController {

    private final MasterDataService service;
    private final CustomerCommandService customers;
    private final ProductCommandService products;
    private final ObjectMapper objectMapper;

    public MasterDataController(
            MasterDataService service,
            CustomerCommandService customers,
            ProductCommandService products,
            ObjectMapper objectMapper) {
        this.service = service;
        this.customers = customers;
        this.products = products;
        this.objectMapper = objectMapper;
    }

    @PostMapping(MasterDataPaths.CUSTOMER)
    void createCustomer(
            JwtAuthenticationToken authentication, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        respond(response, () -> customers.create(subject.username(), subject.tenantId(), body(request)));
    }

    @GetMapping(MasterDataPaths.CUSTOMER)
    void customers(
            JwtAuthenticationToken authentication,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String pageIndex,
            @RequestParam(required = false) String pageSize,
            HttpServletResponse response) throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        respond(response, () -> service.customers(subject.username(), subject.tenantId(), keyword, pageIndex, pageSize));
    }

    @PostMapping(MasterDataPaths.PRODUCT)
    void createProduct(
            JwtAuthenticationToken authentication, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        respond(response, () -> products.create(subject.username(), subject.tenantId(), body(request)));
    }

    @GetMapping(MasterDataPaths.PRODUCT)
    void products(
            JwtAuthenticationToken authentication,
            @RequestParam(required = false) String keyword,
            HttpServletResponse response) throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        respond(response, () -> service.products(subject.username(), subject.tenantId(), keyword));
    }

    @GetMapping(MasterDataPaths.SUPPLIER)
    void suppliers(
            JwtAuthenticationToken authentication,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String level,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String pageIndex,
            @RequestParam(required = false) String pageSize,
            HttpServletResponse response) throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        respond(response, () -> service.suppliers(
                subject.username(), subject.tenantId(), keyword, level, status, pageIndex, pageSize));
    }

    @GetMapping(MasterDataPaths.SUPPLIER + "/code/{code}")
    void supplierByCode(
            JwtAuthenticationToken authentication,
            @PathVariable("code") String code,
            HttpServletResponse response) throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        respond(response, () -> service.supplierByCode(subject.username(), subject.tenantId(), code));
    }

    @GetMapping(MasterDataPaths.SUPPLIER + "/{id}")
    void supplier(
            JwtAuthenticationToken authentication,
            @PathVariable("id") String id,
            HttpServletResponse response) throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        respond(response, () -> service.supplier(subject.username(), subject.tenantId(), id));
    }

    @GetMapping(MasterDataPaths.WAREHOUSE)
    void warehouses(
            JwtAuthenticationToken authentication,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String isActive,
            @RequestParam(required = false) String pageIndex,
            @RequestParam(required = false) String pageSize,
            HttpServletResponse response) throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        respond(response, () -> service.warehouses(
                subject.username(), subject.tenantId(), keyword, type, isActive, pageIndex, pageSize));
    }

    @GetMapping(MasterDataPaths.WAREHOUSE + "/{id}")
    void warehouse(
            JwtAuthenticationToken authentication,
            @PathVariable("id") String id,
            HttpServletResponse response) throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        respond(response, () -> service.warehouse(subject.username(), subject.tenantId(), id));
    }

    @GetMapping(MasterDataPaths.DEPARTMENT)
    void departments(
            JwtAuthenticationToken authentication,
            @RequestParam(required = false) String parentDepartmentId,
            @RequestParam(required = false) String isActive,
            @RequestParam(required = false) String pageIndex,
            @RequestParam(required = false) String pageSize,
            HttpServletResponse response) throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        respond(response, () -> service.departments(
                subject.username(), subject.tenantId(), parentDepartmentId, isActive, pageIndex, pageSize));
    }

    @GetMapping(MasterDataPaths.DEPARTMENT + "/{id}")
    void department(
            JwtAuthenticationToken authentication,
            @PathVariable("id") String id,
            HttpServletResponse response) throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        respond(response, () -> service.department(subject.username(), subject.tenantId(), id));
    }

    private JsonNode body(HttpServletRequest request) {
        final byte[] raw;
        try {
            raw = request.getInputStream().readAllBytes();
        } catch (IOException ex) {
            throw new MasterDataFailures.BadRequest("请求体不是有效的 JSON");
        }
        if (raw.length == 0) {
            return objectMapper.createObjectNode();
        }
        try {
            JsonNode node = objectMapper.readTree(raw);
            if (node == null || node.isNull()) {
                return objectMapper.createObjectNode();
            }
            if (!node.isObject()) {
                throw new MasterDataFailures.BadRequest("请求体必须是 JSON 对象");
            }
            return node;
        } catch (MasterDataFailures.BadRequest ex) {
            throw ex;
        } catch (Exception ex) {
            throw new MasterDataFailures.BadRequest("请求体不是有效的 JSON");
        }
    }

    private void respond(HttpServletResponse response, Supplier<Object> body) throws IOException {
        try {
            write(response, 200, objectMapper.writeValueAsBytes(body.get()));
        } catch (MasterDataFailures.Forbidden ex) {
            write(response, 403, objectMapper.writeValueAsBytes(MasterDataResponse.fail("无权访问", "FORBIDDEN")));
        } catch (MasterDataFailures.NotFound ex) {
            write(response, 404, objectMapper.writeValueAsBytes(MasterDataResponse.fail(ex.getMessage(), "NOT_FOUND")));
        } catch (MasterDataFailures.BadRequest ex) {
            write(response, 400, objectMapper.writeValueAsBytes(MasterDataResponse.fail(ex.getMessage(), "BAD_REQUEST")));
        }
    }

    private static void write(HttpServletResponse response, int status, byte[] body) throws IOException {
        response.setStatus(status);
        response.setHeader(HttpHeaders.CONTENT_TYPE, MasterDataPaths.JSON_UTF8);
        response.setContentLength(body.length);
        response.getOutputStream().write(body);
        response.flushBuffer();
    }
}
