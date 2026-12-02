package com.ainativeerp.service.hr;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import com.ainativeerp.exception.HrFailures;
import com.ainativeerp.mapper.hr.HrMapper;
import com.ainativeerp.model.masterdata.vo.MasterDataPage;
import com.ainativeerp.model.masterdata.vo.MasterDataResponse;
import com.ainativeerp.security.SalesPilotAllowList;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.transaction.annotation.Transactional;

@Configuration(proxyBeanMethods = false)
@Profile("postgres & sales-pilot & master-data-pilot")
class HrConfiguration {

    @Bean
    HrService hrService(HrMapper hr, SalesPilotAllowList allowList, ObjectMapper objectMapper) {
        return new HrService(hr, allowList, objectMapper);
    }
}

public class HrService {

    private static final DateTimeFormatter DAY = DateTimeFormatter.BASIC_ISO_DATE;
    private static final LocalTime LATE_AFTER = LocalTime.of(9, 0);
    private static final BigDecimal EIGHT_HOURS = new BigDecimal("8.00");
    private static final String NIL = "00000000-0000-0000-0000-000000000000";

    private final HrMapper hr;
    private final SalesPilotAllowList allowList;
    private final ObjectMapper objectMapper;

    public HrService(HrMapper hr, SalesPilotAllowList allowList, ObjectMapper objectMapper) {
        this.hr = hr;
        this.allowList = allowList;
        this.objectMapper = objectMapper;
    }

    public static String departmentCode(LocalDateTime when, int suffix) {
        if (suffix < 100 || suffix > 998) {
            throw new IllegalArgumentException("suffix");
        }
        return "DEPT" + DAY.format(when) + suffix;
    }

    public static String employeeCode(LocalDateTime when, int suffix) {
        if (suffix < 1000 || suffix > 9998) {
            throw new IllegalArgumentException("suffix");
        }
        return "EMP" + DAY.format(when) + suffix;
    }

    public static int attendanceStatus(LocalTime checkIn) {
        return checkIn.isAfter(LATE_AFTER) ? 1 : 0;
    }

    public static BigDecimal[] workAndOvertime(LocalTime checkIn, LocalTime checkOut) {
        if (checkIn == null || checkOut == null) {
            return new BigDecimal[] {money("0"), money("0")};
        }
        BigDecimal hours = BigDecimal.valueOf(Duration.between(checkIn, checkOut).getSeconds())
                .divide(BigDecimal.valueOf(3600), 2, RoundingMode.HALF_UP);
        BigDecimal overtime = hours.compareTo(EIGHT_HOURS) > 0
                ? hours.subtract(EIGHT_HOURS).setScale(2, RoundingMode.HALF_UP)
                : money("0");
        return new BigDecimal[] {hours, overtime};
    }

    public static BigDecimal netSalary(
            BigDecimal base,
            BigDecimal performance,
            BigDecimal overtime,
            BigDecimal allowance,
            BigDecimal deduction,
            BigDecimal socialSecurity,
            BigDecimal housingFund,
            BigDecimal incomeTax) {
        return base.add(performance).add(overtime).add(allowance)
                .subtract(deduction).subtract(socialSecurity).subtract(housingFund).subtract(incomeTax)
                .setScale(2, RoundingMode.HALF_UP);
    }

    @Transactional
    public MasterDataResponse<JsonNode> createDepartment(String username, String tenantId, JsonNode body) {
        authorize(username, tenantId);
        String name = text(body, "departmentName");
        if (name == null || name.isBlank()) {
            throw new HrFailures.BadRequest("部门名称不能为空");
        }
        LocalDateTime now = utcNow();
        String code = text(body, "departmentCode");
        if (code == null || code.isBlank()) {
            code = departmentCode(LocalDateTime.now(), ThreadLocalRandom.current().nextInt(100, 999));
        }
        String parent = optionalUuid(body, "parentDepartmentId");
        String id = UUID.randomUUID().toString();
        hr.insertDepartment(id, now, code, name, flag(body, "isActive"), parent.isEmpty() ? 1 : 2,
                text(body, "manager"), parent, text(body, "phone"), text(body, "remark"));
        return MasterDataResponse.ok(readObject(hr.findDepartment(id), id));
    }

    @Transactional
    public MasterDataResponse<JsonNode> updateDepartment(String username, String tenantId, String id, JsonNode body) {
        authorize(username, tenantId);
        String departmentId = pathUuid(id);
        String name = text(body, "departmentName");
        if (hr.updateDepartment(
                departmentId,
                name == null || name.isBlank() ? null : name,
                optionalUuid(body, "parentDepartmentId"),
                text(body, "manager"),
                text(body, "phone"),
                flag(body, "isActive"),
                text(body, "remark"),
                utcNow()) != 1) {
            throw missing(departmentId);
        }
        return MasterDataResponse.ok(readObject(hr.findDepartment(departmentId), departmentId));
    }

    @Transactional
    public MasterDataResponse<JsonNode> createEmployee(String username, String tenantId, JsonNode body) {
        authorize(username, tenantId);
        String name = text(body, "name");
        if (name == null || name.isBlank()) {
            throw new HrFailures.BadRequest("员工姓名不能为空");
        }
        LocalDateTime now = utcNow();
        String code = text(body, "employeeCode");
        if (code == null || code.isBlank()) {
            code = employeeCode(LocalDateTime.now(), ThreadLocalRandom.current().nextInt(1000, 9999));
        }
        String id = UUID.randomUUID().toString();
        hr.insertEmployee(
                id,
                text(body, "address"),
                money(body, "baseSalary"),
                dateOr(body, "birthDate", LocalDateTime.now().minusYears(25)),
                now,
                requiredUuid(body, "departmentId"),
                text(body, "email"),
                code,
                enumValue(body, "gender"),
                dateOr(body, "hireDate", now),
                text(body, "idCard"),
                name,
                text(body, "phone"),
                text(body, "position"),
                text(body, "remark"));
        return MasterDataResponse.ok(employeeView(id));
    }

    @Transactional
    public MasterDataResponse<JsonNode> updateEmployee(String username, String tenantId, String id, JsonNode body) {
        authorize(username, tenantId);
        String employeeId = pathUuid(id);
        String departmentId = text(body, "departmentId");
        if (departmentId != null && !departmentId.isBlank() && !NIL.equals(departmentId)) {
            departmentId = uuid(departmentId, "departmentId");
        }
        BigDecimal salary = moneyOrNull(body, "baseSalary");
        if (salary != null && salary.compareTo(BigDecimal.ZERO) <= 0) {
            salary = null;
        }
        LocalDateTime birthDate = text(body, "birthDate") == null ? null : parseTimestamp(text(body, "birthDate"), "birthDate");
        if (hr.updateEmployee(
                employeeId,
                blankToNull(text(body, "name")),
                text(body, "idCard"),
                enumValue(body, "gender"),
                birthDate,
                text(body, "phone"),
                text(body, "email"),
                text(body, "address"),
                departmentId,
                text(body, "position"),
                salary,
                text(body, "remark"),
                utcNow()) != 1) {
            throw missing(employeeId);
        }
        return MasterDataResponse.ok(employeeView(employeeId));
    }

    @Transactional
    public MasterDataResponse<JsonNode> terminateEmployee(String username, String tenantId, String id) {
        authorize(username, tenantId);
        String employeeId = pathUuid(id);
        Integer status = hr.employeeStatus(employeeId);
        if (status == null) {
            throw missing(employeeId);
        }
        if (status == 2) {
            throw new HrFailures.Conflict("员工已离职");
        }
        if (hr.terminateEmployee(employeeId, utcNow()) != 1) {
            throw new HrFailures.Conflict("员工已离职");
        }
        return MasterDataResponse.ok(employeeView(employeeId), "已离职");
    }

    @Transactional(readOnly = true)
    public MasterDataResponse<JsonNode> employee(String username, String tenantId, String id) {
        authorize(username, tenantId);
        String employeeId = pathUuid(id);
        return MasterDataResponse.ok(employeeView(employeeId));
    }

    private JsonNode employeeView(String id) {
        JsonNode row = readObject(hr.findEmployee(id), id);
        if (row.has("idCard") || row.has("baseSalary")) {
            throw new IllegalStateException("employee response exposed a restricted field");
        }
        return row;
    }

    @Transactional
    public MasterDataResponse<JsonNode> checkIn(String username, String tenantId, JsonNode body) {
        authorize(username, tenantId);
        String employeeId = requiredUuid(body, "employeeId");
        LocalDate date = attendanceDate(body);
        if (hr.countAttendanceOn(employeeId, date) > 0) {
            throw new HrFailures.Conflict("今天已签到");
        }
        LocalTime now = LocalTime.now().withNano(0);
        String id = UUID.randomUUID().toString();
        hr.insertAttendance(id, date.atStartOfDay(), now, utcNow(), employeeId, attendanceStatus(now));
        return MasterDataResponse.ok(readObject(hr.findAttendance(id), id), "签到成功");
    }

    @Transactional
    public MasterDataResponse<JsonNode> checkOut(String username, String tenantId, String id) {
        authorize(username, tenantId);
        String attendanceId = pathUuid(id);
        JsonNode state = readObject(hr.attendanceState(attendanceId), attendanceId);
        if ("closed".equals(state.path("state").asText())) {
            throw new HrFailures.Conflict("已签退");
        }
        LocalTime checkIn = parseClock(state.path("checkInTime").asText(null));
        LocalTime checkOut = LocalTime.now().withNano(0);
        BigDecimal[] hours = workAndOvertime(checkIn, checkOut);
        if (hr.checkoutAttendance(attendanceId, checkOut, hours[0], hours[1], utcNow()) != 1) {
            throw new HrFailures.Conflict("已签退");
        }
        return MasterDataResponse.ok(readObject(hr.findAttendance(attendanceId), attendanceId), "签退成功");
    }

    @Transactional(readOnly = true)
    public MasterDataResponse<JsonNode> attendance(String username, String tenantId, String id) {
        authorize(username, tenantId);
        return MasterDataResponse.ok(readObject(hr.findAttendance(pathUuid(id)), pathUuid(id)));
    }

    @Transactional
    public MasterDataResponse<JsonNode> createLeave(String username, String tenantId, JsonNode body) {
        authorize(username, tenantId);
        LocalDateTime start = requiredDate(body, "startDate");
        LocalDateTime end = requiredDate(body, "endDate");
        String id = UUID.randomUUID().toString();
        hr.insertLeave(
                id,
                utcNow(),
                money(body, "days"),
                requiredUuid(body, "employeeId"),
                end,
                text(body, "reason"),
                text(body, "remark"),
                start,
                enumValue(body, "type"));
        return MasterDataResponse.ok(readObject(hr.findLeave(id), id), "请假申请已创建");
    }

    @Transactional
    public MasterDataResponse<JsonNode> submitLeave(String username, String tenantId, String id) {
        return moveLeave(username, tenantId, id, 0, 1, "只有草稿状态的请假单才能提交", "已提交");
    }

    @Transactional
    public MasterDataResponse<JsonNode> approveLeave(String username, String tenantId, String id, String approvedBy) {
        return decideLeave(username, tenantId, id, approvedBy, 2, "只有待审批的请假单才能审批", "审批通过");
    }

    @Transactional
    public MasterDataResponse<JsonNode> rejectLeave(String username, String tenantId, String id, String approvedBy) {
        return decideLeave(username, tenantId, id, approvedBy, 3, "只有待审批的请假单才能拒绝", "已驳回");
    }

    @Transactional
    public MasterDataResponse<JsonNode> cancelLeave(String username, String tenantId, String id) {
        authorize(username, tenantId);
        String leaveId = pathUuid(id);
        Integer status = hr.leaveStatus(leaveId);
        if (status == null) {
            throw missing(leaveId);
        }
        if (status == 2) {
            throw new HrFailures.Conflict("已批准的请假单不能取消");
        }
        if (hr.updateLeaveStatus(leaveId, status, 4, utcNow()) != 1) {
            throw new HrFailures.Conflict("已批准的请假单不能取消");
        }
        return MasterDataResponse.ok(readObject(hr.findLeave(leaveId), leaveId), "已取消");
    }

    @Transactional(readOnly = true)
    public MasterDataResponse<JsonNode> leave(String username, String tenantId, String id) {
        authorize(username, tenantId);
        return MasterDataResponse.ok(readObject(hr.findLeave(pathUuid(id)), pathUuid(id)));
    }

    @Transactional(readOnly = true)
    public MasterDataPage<JsonNode> leaves(
            String username, String tenantId, String employeeId, String type, String status, String pageIndex, String pageSize) {
        authorize(username, tenantId);
        Window window = Window.of(pageIndex, pageSize);
        String employee = blankToNullUuid(employeeId, "employeeId");
        Integer parsedType = parseInteger(type, "type");
        Integer parsedStatus = parseInteger(status, "status");
        return MasterDataPage.ok(
                readList(hr.selectLeaves(employee, parsedType, parsedStatus, window.offset(), window.pageSize())),
                hr.countLeaves(employee, parsedType, parsedStatus),
                window.pageIndex(),
                window.pageSize());
    }

    @Transactional
    public MasterDataResponse<JsonNode> createSalary(String username, String tenantId, JsonNode body) {
        authorize(username, tenantId);
        BigDecimal base = money(body, "baseSalary");
        BigDecimal performance = money(body, "performanceSalary");
        BigDecimal overtime = money(body, "overtimePay");
        BigDecimal allowance = money(body, "allowance");
        BigDecimal deduction = money(body, "deduction");
        BigDecimal social = money(body, "socialSecurity");
        BigDecimal housing = money(body, "housingFund");
        BigDecimal tax = money(body, "incomeTax");
        LocalDateTime now = utcNow();
        String month = text(body, "salaryMonth");
        if (month == null || month.isBlank()) {
            month = YearMonth.now().toString();
        }
        if (month.length() > 7) {
            throw new HrFailures.BadRequest("salaryMonth 不是有效月份");
        }
        String id = UUID.randomUUID().toString();
        hr.insertSalary(
                id,
                allowance,
                base,
                now,
                deduction,
                requiredUuid(body, "employeeId"),
                housing,
                tax,
                netSalary(base, performance, overtime, allowance, deduction, social, housing, tax),
                overtime,
                dateOr(body, "paymentDate", now),
                performance,
                text(body, "remark"),
                month,
                social);
        return MasterDataResponse.ok(readObject(hr.findSalary(id), id));
    }

    @Transactional
    public MasterDataResponse<JsonNode> confirmSalary(String username, String tenantId, String id) {
        return moveSalary(username, tenantId, id, 0, 1, "只有草稿状态的薪资记录才能确认", "已确认");
    }

    @Transactional
    public MasterDataResponse<JsonNode> paySalary(String username, String tenantId, String id) {
        authorize(username, tenantId);
        String salaryId = pathUuid(id);
        Integer status = hr.salaryStatus(salaryId);
        if (status == null) {
            throw missing(salaryId);
        }
        if (status != 1) {
            throw new HrFailures.Conflict("只有已确认的薪资记录才能发放");
        }
        if (hr.paySalary(salaryId, utcNow()) != 1) {
            throw new HrFailures.Conflict("只有已确认的薪资记录才能发放");
        }
        return MasterDataResponse.ok(readObject(hr.findSalary(salaryId), salaryId), "已发放");
    }

    @Transactional
    public MasterDataResponse<JsonNode> cancelSalary(String username, String tenantId, String id) {
        authorize(username, tenantId);
        String salaryId = pathUuid(id);
        Integer status = hr.salaryStatus(salaryId);
        if (status == null) {
            throw missing(salaryId);
        }
        if (status == 2) {
            throw new HrFailures.Conflict("已发放的薪资记录不能取消");
        }
        if (hr.updateSalaryStatus(salaryId, status, 3, utcNow()) != 1) {
            throw new HrFailures.Conflict("已发放的薪资记录不能取消");
        }
        return MasterDataResponse.ok(readObject(hr.findSalary(salaryId), salaryId), "已取消");
    }

    @Transactional(readOnly = true)
    public MasterDataResponse<JsonNode> salary(String username, String tenantId, String id) {
        authorize(username, tenantId);
        return MasterDataResponse.ok(readObject(hr.findSalary(pathUuid(id)), pathUuid(id)));
    }

    @Transactional(readOnly = true)
    public MasterDataPage<JsonNode> salaries(
            String username,
            String tenantId,
            String employeeId,
            String salaryMonth,
            String status,
            String pageIndex,
            String pageSize) {
        authorize(username, tenantId);
        Window window = Window.of(pageIndex, pageSize);
        String employee = blankToNullUuid(employeeId, "employeeId");
        String month = salaryMonth == null || salaryMonth.isBlank() ? null : salaryMonth;
        Integer parsedStatus = parseInteger(status, "status");
        return MasterDataPage.ok(
                readList(hr.selectSalaries(employee, month, parsedStatus, window.offset(), window.pageSize())),
                hr.countSalaries(employee, month, parsedStatus),
                window.pageIndex(),
                window.pageSize());
    }

    private MasterDataResponse<JsonNode> moveLeave(
            String username, String tenantId, String id, int expected, int next, String conflict, String message) {
        authorize(username, tenantId);
        String leaveId = pathUuid(id);
        Integer status = hr.leaveStatus(leaveId);
        if (status == null) {
            throw missing(leaveId);
        }
        if (status != expected) {
            throw new HrFailures.Conflict(conflict);
        }
        if (hr.updateLeaveStatus(leaveId, expected, next, utcNow()) != 1) {
            throw new HrFailures.Conflict(conflict);
        }
        return MasterDataResponse.ok(readObject(hr.findLeave(leaveId), leaveId), message);
    }

    private MasterDataResponse<JsonNode> decideLeave(
            String username, String tenantId, String id, String approvedBy, int next, String conflict, String message) {
        authorize(username, tenantId);
        String leaveId = pathUuid(id);
        Integer status = hr.leaveStatus(leaveId);
        if (status == null) {
            throw missing(leaveId);
        }
        if (status != 1) {
            throw new HrFailures.Conflict(conflict);
        }
        if (hr.decideLeave(leaveId, 1, next, approvedBy == null ? "" : approvedBy, utcNow()) != 1) {
            throw new HrFailures.Conflict(conflict);
        }
        return MasterDataResponse.ok(readObject(hr.findLeave(leaveId), leaveId), message);
    }

    private MasterDataResponse<JsonNode> moveSalary(
            String username, String tenantId, String id, int expected, int next, String conflict, String message) {
        authorize(username, tenantId);
        String salaryId = pathUuid(id);
        Integer status = hr.salaryStatus(salaryId);
        if (status == null) {
            throw missing(salaryId);
        }
        if (status != expected) {
            throw new HrFailures.Conflict(conflict);
        }
        if (hr.updateSalaryStatus(salaryId, expected, next, utcNow()) != 1) {
            throw new HrFailures.Conflict(conflict);
        }
        return MasterDataResponse.ok(readObject(hr.findSalary(salaryId), salaryId), message);
    }

    private void authorize(String username, String tenantId) {
        if (!allowList.permits(username, tenantId)) {
            throw new HrFailures.AccessDenied();
        }
    }

    private static HrFailures.NotFound missing(String id) {
        return new HrFailures.NotFound("找不到记录：" + id);
    }

    private JsonNode readObject(String json, String id) {
        if (json == null || json.isBlank()) {
            throw missing(id);
        }
        try {
            JsonNode node = objectMapper.readTree(json);
            if (!node.isObject()) {
                throw new IllegalStateException("hr row is not an object");
            }
            return node;
        } catch (HrFailures.NotFound ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("hr row is not json", ex);
        }
    }

    private List<JsonNode> readList(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            JsonNode node = objectMapper.readTree(json);
            if (!(node instanceof ArrayNode array)) {
                return List.of();
            }
            List<JsonNode> items = new ArrayList<>();
            array.forEach(items::add);
            return items;
        } catch (Exception ex) {
            throw new IllegalStateException("hr list is not json", ex);
        }
    }

    private static LocalDateTime utcNow() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }

    private static LocalDate attendanceDate(JsonNode body) {
        String raw = text(body, "attendanceDate");
        if (raw == null || raw.isBlank()) {
            return LocalDate.now();
        }
        LocalDateTime parsed = parseTimestamp(raw, "attendanceDate");
        return parsed.toLocalDate();
    }

    private static LocalTime parseClock(String raw) {
        if (raw == null || raw.isBlank() || "null".equals(raw)) {
            return null;
        }
        return LocalTime.parse(raw);
    }

    private static String requiredUuid(JsonNode body, String field) {
        String value = text(body, field);
        if (value == null || value.isBlank()) {
            throw new HrFailures.BadRequest(field + " 不能为空");
        }
        return uuid(value, field);
    }

    private static String optionalUuid(JsonNode body, String field) {
        String value = text(body, field);
        if (value == null || value.isBlank()) {
            return "";
        }
        return uuid(value, field);
    }

    private static String blankToNullUuid(String raw, String field) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return uuid(raw, field);
    }

    private static String pathUuid(String raw) {
        return uuid(raw, "id");
    }

    private static String uuid(String raw, String field) {
        try {
            return UUID.fromString(raw.trim()).toString();
        } catch (RuntimeException ex) {
            throw new HrFailures.BadRequest(field + " 不是有效标识");
        }
    }

    private static String text(JsonNode body, String field) {
        if (body == null || body.isNull()) {
            return null;
        }
        JsonNode node = body.get(field);
        if (node == null || node.isNull()) {
            return null;
        }
        return node.asText();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private static boolean flag(JsonNode body, String field) {
        JsonNode node = body == null ? null : body.get(field);
        if (node == null || node.isNull()) {
            return false;
        }
        if (node.isBoolean()) {
            return node.booleanValue();
        }
        throw new HrFailures.BadRequest(field + " 不是有效布尔值");
    }

    private static BigDecimal money(JsonNode body, String field) {
        BigDecimal value = moneyOrNull(body, field);
        return value == null ? money("0") : value;
    }

    private static BigDecimal moneyOrNull(JsonNode body, String field) {
        JsonNode node = body == null ? null : body.get(field);
        if (node == null || node.isNull()) {
            return null;
        }
        try {
            return new BigDecimal(node.asText()).setScale(2, RoundingMode.HALF_UP);
        } catch (NumberFormatException ex) {
            throw new HrFailures.BadRequest(field + " 不是有效金额");
        }
    }

    private static BigDecimal money(String value) {
        return new BigDecimal(value).setScale(2, RoundingMode.HALF_UP);
    }

    private static int enumValue(JsonNode body, String field) {
        JsonNode node = body == null ? null : body.get(field);
        if (node == null || node.isNull()) {
            return 0;
        }
        try {
            return Integer.parseInt(node.asText());
        } catch (NumberFormatException ex) {
            throw new HrFailures.BadRequest(field + " 不是有效枚举");
        }
    }

    private static LocalDateTime requiredDate(JsonNode body, String field) {
        LocalDateTime parsed = parseTimestamp(text(body, field), field);
        if (parsed == null) {
            throw new HrFailures.BadRequest(field + " 不能为空");
        }
        return parsed;
    }

    private static LocalDateTime dateOr(JsonNode body, String field, LocalDateTime fallback) {
        LocalDateTime parsed = parseTimestamp(text(body, field), field);
        return parsed == null ? fallback : parsed;
    }

    private static LocalDateTime parseTimestamp(String raw, String name) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String text = raw.trim();
        try {
            return LocalDateTime.parse(text);
        } catch (DateTimeParseException ignored) {
            // 继续尝试带时区或纯日期。
        }
        try {
            return OffsetDateTime.parse(text).withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();
        } catch (DateTimeParseException ignored) {
            // 继续尝试纯日期。
        }
        try {
            return LocalDate.parse(text).atStartOfDay();
        } catch (DateTimeParseException ex) {
            throw new HrFailures.BadRequest(name + " 不是有效日期");
        }
    }

    private static Integer parseInteger(String raw, String name) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Integer.valueOf(raw.trim());
        } catch (NumberFormatException ex) {
            throw new HrFailures.BadRequest(name + " 不是有效数字");
        }
    }

    private record Window(int pageIndex, int pageSize, long offset) {

        static Window of(String pageIndexRaw, String pageSizeRaw) {
            int index = positive(pageIndexRaw, 1, "pageIndex");
            int size = positive(pageSizeRaw, 20, "pageSize");
            return new Window(index, size, (long) (index - 1) * size);
        }

        private static int positive(String raw, int defaultValue, String name) {
            if (raw == null || raw.isBlank()) {
                return defaultValue;
            }
            final long parsed;
            try {
                parsed = Long.parseLong(raw.trim());
            } catch (NumberFormatException ex) {
                throw new HrFailures.BadRequest(name + " 必须大于 0");
            }
            if (parsed < 1 || parsed > Integer.MAX_VALUE) {
                throw new HrFailures.BadRequest(name + " 必须大于 0");
            }
            return (int) parsed;
        }
    }
}
