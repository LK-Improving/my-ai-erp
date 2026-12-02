package com.ainativeerp.service.hr;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.LocalTime;

import com.ainativeerp.exception.HrFailures;
import com.ainativeerp.mapper.hr.HrMapper;
import com.ainativeerp.security.SalesPilotAllowList;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class HrServiceTest {

    private static final String USER = "admin";
    private static final String TENANT = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
    private static final String ID = "11111111-1111-1111-1111-111111111111";

    private HrMapper mapper;
    private HrService service;
    private ObjectMapper json;

    @BeforeEach
    void setUp() {
        mapper = mock(HrMapper.class);
        json = new ObjectMapper();
        service = new HrService(mapper, SalesPilotAllowList.parse(USER + "@" + TENANT), json);
    }

    @Test
    void codesStatusAndNetPayMatchDotNet() {
        assertThat(HrService.departmentCode(LocalDateTime.of(2026, 7, 9, 8, 0), 100)).isEqualTo("DEPT20260709100");
        assertThat(HrService.employeeCode(LocalDateTime.of(2026, 7, 9, 8, 0), 1000)).isEqualTo("EMP202607091000");
        assertThat(HrService.attendanceStatus(LocalTime.of(9, 0))).isZero();
        assertThat(HrService.attendanceStatus(LocalTime.of(9, 1))).isEqualTo(1);
        BigDecimal[] hours = HrService.workAndOvertime(LocalTime.of(9, 0), LocalTime.of(18, 30));
        assertThat(hours[0]).isEqualByComparingTo("9.50");
        assertThat(hours[1]).isEqualByComparingTo("1.50");
        assertThat(HrService.netSalary(
                new BigDecimal("10000"),
                new BigDecimal("1000"),
                new BigDecimal("200"),
                new BigDecimal("300"),
                new BigDecimal("100"),
                new BigDecimal("800"),
                new BigDecimal("500"),
                new BigDecimal("200"))).isEqualByComparingTo("9900.00");
    }

    @Test
    void terminatedEmployeeAndApprovedLeaveCannotChange() {
        when(mapper.employeeStatus(ID)).thenReturn(2);
        assertThatThrownBy(() -> service.terminateEmployee(USER, TENANT, ID))
                .isInstanceOf(HrFailures.Conflict.class)
                .hasMessage("员工已离职");
        verify(mapper, never()).terminateEmployee(any(), any());

        when(mapper.leaveStatus(ID)).thenReturn(2);
        assertThatThrownBy(() -> service.cancelLeave(USER, TENANT, ID))
                .isInstanceOf(HrFailures.Conflict.class)
                .hasMessage("已批准的请假单不能取消");
        verify(mapper, never()).updateLeaveStatus(any(), anyInt(), anyInt(), any());
    }

    @Test
    void duplicateCheckInAndPaidSalaryAreRejected() {
        when(mapper.countAttendanceOn(any(), any())).thenReturn(1L);
        ObjectNode checkIn = json.createObjectNode().put("employeeId", ID);
        assertThatThrownBy(() -> service.checkIn(USER, TENANT, checkIn))
                .isInstanceOf(HrFailures.Conflict.class)
                .hasMessage("今天已签到");
        verify(mapper, never()).insertAttendance(any(), any(), any(), any(), any(), anyInt());

        when(mapper.salaryStatus(ID)).thenReturn(2);
        assertThatThrownBy(() -> service.cancelSalary(USER, TENANT, ID))
                .isInstanceOf(HrFailures.Conflict.class)
                .hasMessage("已发放的薪资记录不能取消");
        when(mapper.salaryStatus(ID)).thenReturn(0);
        assertThatThrownBy(() -> service.paySalary(USER, TENANT, ID))
                .isInstanceOf(HrFailures.Conflict.class)
                .hasMessage("只有已确认的薪资记录才能发放");
    }

    @Test
    void employeeDetailDoesNotExposeRestrictedFields() {
        when(mapper.findEmployee(ID)).thenReturn("{\"id\":\"" + ID + "\",\"name\":\"Ada\"}");
        assertThat(service.employee(USER, TENANT, ID).data().has("idCard")).isFalse();
        assertThat(service.employee(USER, TENANT, ID).data().has("baseSalary")).isFalse();

        when(mapper.findEmployee(ID)).thenReturn("{\"id\":\"" + ID + "\",\"idCard\":\"secret\"}");
        assertThatThrownBy(() -> service.employee(USER, TENANT, ID))
                .isInstanceOf(IllegalStateException.class);
    }
}
