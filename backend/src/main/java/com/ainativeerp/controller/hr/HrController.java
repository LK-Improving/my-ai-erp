package com.ainativeerp.controller.hr;

import java.io.IOException;

import com.ainativeerp.controller.sales.SalesSnapshotController;
import com.ainativeerp.exception.HrFailures;
import com.ainativeerp.security.PilotSubject;
import com.ainativeerp.service.hr.HrService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 部门、员工、考勤的写入和详情，以及请假、工资。
 * 部门列表和详情、员工列表、考勤列表仍由原有 GET 承接。
 */
@Controller
@Profile("postgres & sales-pilot & master-data-pilot")
public class HrController {

    private final HrService hr;
    private final ObjectMapper objectMapper;

    public HrController(HrService hr, ObjectMapper objectMapper) {
        this.hr = hr;
        this.objectMapper = objectMapper;
    }

    @PostMapping("/api/Department")
    void createDepartment(JwtAuthenticationToken authentication, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, hr.createDepartment(subject.username(), subject.tenantId(), body(request)));
    }

    @PutMapping("/api/Department/{id}")
    void updateDepartment(
            JwtAuthenticationToken authentication, @PathVariable String id, HttpServletRequest request,
            HttpServletResponse response) throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, hr.updateDepartment(subject.username(), subject.tenantId(), id, body(request)));
    }

    @PostMapping("/api/Employee")
    void createEmployee(JwtAuthenticationToken authentication, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, hr.createEmployee(subject.username(), subject.tenantId(), body(request)));
    }

    @PutMapping("/api/Employee/{id}")
    void updateEmployee(
            JwtAuthenticationToken authentication, @PathVariable String id, HttpServletRequest request,
            HttpServletResponse response) throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, hr.updateEmployee(subject.username(), subject.tenantId(), id, body(request)));
    }

    @GetMapping("/api/Employee/{id}")
    void employee(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, hr.employee(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/Employee/{id}/terminate")
    void terminateEmployee(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, hr.terminateEmployee(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/Attendance/checkin")
    void checkIn(JwtAuthenticationToken authentication, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, hr.checkIn(subject.username(), subject.tenantId(), body(request)));
    }

    @PostMapping("/api/Attendance/{id}/checkout")
    void checkOut(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, hr.checkOut(subject.username(), subject.tenantId(), id));
    }

    @GetMapping("/api/Attendance/{id}")
    void attendance(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, hr.attendance(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/Leave")
    void createLeave(JwtAuthenticationToken authentication, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, hr.createLeave(subject.username(), subject.tenantId(), body(request)));
    }

    @GetMapping("/api/Leave")
    void leaves(
            JwtAuthenticationToken authentication,
            @RequestParam(required = false) String employeeId,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String pageIndex,
            @RequestParam(required = false) String pageSize,
            HttpServletResponse response) throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, hr.leaves(
                subject.username(), subject.tenantId(), employeeId, type, status, pageIndex, pageSize));
    }

    @GetMapping("/api/Leave/{id}")
    void leave(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, hr.leave(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/Leave/{id}/submit")
    void submitLeave(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, hr.submitLeave(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/Leave/{id}/approve")
    void approveLeave(
            JwtAuthenticationToken authentication, @PathVariable String id, HttpServletRequest request,
            HttpServletResponse response) throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, hr.approveLeave(subject.username(), subject.tenantId(), id, quoted(request)));
    }

    @PostMapping("/api/Leave/{id}/reject")
    void rejectLeave(
            JwtAuthenticationToken authentication, @PathVariable String id, HttpServletRequest request,
            HttpServletResponse response) throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, hr.rejectLeave(subject.username(), subject.tenantId(), id, quoted(request)));
    }

    @PostMapping("/api/Leave/{id}/cancel")
    void cancelLeave(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, hr.cancelLeave(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/Salary")
    void createSalary(JwtAuthenticationToken authentication, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, hr.createSalary(subject.username(), subject.tenantId(), body(request)));
    }

    @GetMapping("/api/Salary")
    void salaries(
            JwtAuthenticationToken authentication,
            @RequestParam(required = false) String employeeId,
            @RequestParam(required = false) String salaryMonth,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String pageIndex,
            @RequestParam(required = false) String pageSize,
            HttpServletResponse response) throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, hr.salaries(
                subject.username(), subject.tenantId(), employeeId, salaryMonth, status, pageIndex, pageSize));
    }

    @GetMapping("/api/Salary/{id}")
    void salary(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, hr.salary(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/Salary/{id}/confirm")
    void confirmSalary(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, hr.confirmSalary(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/Salary/{id}/pay")
    void paySalary(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, hr.paySalary(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/Salary/{id}/cancel")
    void cancelSalary(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, hr.cancelSalary(subject.username(), subject.tenantId(), id));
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
                throw new HrFailures.BadRequest("请求体必须是 JSON 对象");
            }
            return node;
        } catch (HrFailures.BadRequest ex) {
            throw ex;
        } catch (Exception ex) {
            throw new HrFailures.BadRequest("请求体不是有效的 JSON");
        }
    }

    private String quoted(HttpServletRequest request) throws IOException {
        byte[] raw = request.getInputStream().readAllBytes();
        if (raw.length == 0) {
            return "";
        }
        try {
            JsonNode node = objectMapper.readTree(raw);
            if (node == null || node.isNull()) {
                return "";
            }
            if (!node.isTextual()) {
                throw new HrFailures.BadRequest("approvedBy 必须是字符串");
            }
            return node.asText();
        } catch (HrFailures.BadRequest ex) {
            throw ex;
        } catch (Exception ex) {
            throw new HrFailures.BadRequest("请求体不是有效的 JSON");
        }
    }

    private void write(HttpServletResponse response, Object body) throws IOException {
        SalesSnapshotController.writeJson(response, 200, objectMapper.writeValueAsBytes(body));
    }
}
