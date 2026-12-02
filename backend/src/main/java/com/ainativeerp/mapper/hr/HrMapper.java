package com.ainativeerp.mapper.hr;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface HrMapper {

    @Insert("""
            INSERT INTO "Departments" (
                "Id", "CreatedAt", "DepartmentCode", "DepartmentName", "IsActive", "IsDeleted",
                "Level", "Manager", "ParentDepartmentId", "Phone", "Remark")
            VALUES (
                CAST(#{id} AS uuid), #{createdAt,jdbcType=TIMESTAMP}, #{departmentCode}, #{departmentName},
                #{active}, FALSE, #{level}, COALESCE(#{manager}, ''),
                CAST(NULLIF(#{parentDepartmentId,jdbcType=VARCHAR}, '') AS uuid),
                COALESCE(#{phone}, ''), COALESCE(#{remark}, ''))
            """)
    int insertDepartment(
            @Param("id") String id,
            @Param("createdAt") LocalDateTime createdAt,
            @Param("departmentCode") String departmentCode,
            @Param("departmentName") String departmentName,
            @Param("active") boolean active,
            @Param("level") int level,
            @Param("manager") String manager,
            @Param("parentDepartmentId") String parentDepartmentId,
            @Param("phone") String phone,
            @Param("remark") String remark);

    @Update("""
            UPDATE "Departments"
            SET "DepartmentName" = COALESCE(#{departmentName}, "DepartmentName"),
                "ParentDepartmentId" = CAST(NULLIF(#{parentDepartmentId,jdbcType=VARCHAR}, '') AS uuid),
                "Manager" = COALESCE(#{manager}, "Manager"),
                "Phone" = COALESCE(#{phone}, "Phone"),
                "IsActive" = #{active},
                "Remark" = COALESCE(#{remark}, "Remark"),
                "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE
            """)
    int updateDepartment(
            @Param("id") String id,
            @Param("departmentName") String departmentName,
            @Param("parentDepartmentId") String parentDepartmentId,
            @Param("manager") String manager,
            @Param("phone") String phone,
            @Param("active") boolean active,
            @Param("remark") String remark,
            @Param("updatedAt") LocalDateTime updatedAt);

    @Select("""
            SELECT to_jsonb(row_data)::text FROM (
                SELECT "Id" AS "id", "DepartmentCode" AS "departmentCode",
                    "DepartmentName" AS "departmentName", "ParentDepartmentId" AS "parentDepartmentId",
                    "Manager" AS "manager", "Phone" AS "phone", "Level" AS "level",
                    "IsActive" AS "isActive", "Remark" AS "remark"
                FROM "Departments"
                WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE
            ) row_data
            """)
    String findDepartment(@Param("id") String id);

    @Insert("""
            INSERT INTO "Employees" (
                "Id", "Address", "BaseSalary", "BirthDate", "CreatedAt", "DepartmentId", "Email",
                "EmployeeCode", "Gender", "HireDate", "IdCard", "IsDeleted", "Name", "Phone",
                "Position", "Remark", "Status")
            VALUES (
                CAST(#{id} AS uuid), COALESCE(#{address}, ''), #{baseSalary,jdbcType=NUMERIC},
                #{birthDate,jdbcType=TIMESTAMP}, #{createdAt,jdbcType=TIMESTAMP}, CAST(#{departmentId} AS uuid),
                COALESCE(#{email}, ''), #{employeeCode}, #{gender}, #{hireDate,jdbcType=TIMESTAMP},
                COALESCE(#{idCard}, ''), FALSE, #{name}, COALESCE(#{phone}, ''),
                COALESCE(#{position}, ''), COALESCE(#{remark}, ''), 0)
            """)
    int insertEmployee(
            @Param("id") String id,
            @Param("address") String address,
            @Param("baseSalary") BigDecimal baseSalary,
            @Param("birthDate") LocalDateTime birthDate,
            @Param("createdAt") LocalDateTime createdAt,
            @Param("departmentId") String departmentId,
            @Param("email") String email,
            @Param("employeeCode") String employeeCode,
            @Param("gender") int gender,
            @Param("hireDate") LocalDateTime hireDate,
            @Param("idCard") String idCard,
            @Param("name") String name,
            @Param("phone") String phone,
            @Param("position") String position,
            @Param("remark") String remark);

    @Update("""
            UPDATE "Employees"
            SET "Name" = COALESCE(#{name}, "Name"),
                "IdCard" = COALESCE(#{idCard}, "IdCard"),
                "Gender" = #{gender},
                "BirthDate" = COALESCE(#{birthDate,jdbcType=TIMESTAMP}, "BirthDate"),
                "Phone" = COALESCE(#{phone}, "Phone"),
                "Email" = COALESCE(#{email}, "Email"),
                "Address" = COALESCE(#{address}, "Address"),
                "DepartmentId" = CASE
                    WHEN #{departmentId,jdbcType=VARCHAR} IS NULL
                         OR #{departmentId,jdbcType=VARCHAR} = ''
                         OR #{departmentId,jdbcType=VARCHAR} = '00000000-0000-0000-0000-000000000000'
                    THEN "DepartmentId"
                    ELSE CAST(#{departmentId,jdbcType=VARCHAR} AS uuid)
                END,
                "Position" = COALESCE(#{position}, "Position"),
                "BaseSalary" = CASE
                    WHEN #{baseSalary,jdbcType=NUMERIC} IS NULL OR #{baseSalary,jdbcType=NUMERIC} <= 0
                    THEN "BaseSalary"
                    ELSE #{baseSalary,jdbcType=NUMERIC}
                END,
                "Remark" = COALESCE(#{remark}, "Remark"),
                "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE
            """)
    int updateEmployee(
            @Param("id") String id,
            @Param("name") String name,
            @Param("idCard") String idCard,
            @Param("gender") int gender,
            @Param("birthDate") LocalDateTime birthDate,
            @Param("phone") String phone,
            @Param("email") String email,
            @Param("address") String address,
            @Param("departmentId") String departmentId,
            @Param("position") String position,
            @Param("baseSalary") BigDecimal baseSalary,
            @Param("remark") String remark,
            @Param("updatedAt") LocalDateTime updatedAt);

    @Select("""
            SELECT "Status" FROM "Employees"
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE
            """)
    Integer employeeStatus(@Param("id") String id);

    @Update("""
            UPDATE "Employees"
            SET "Status" = 2,
                "TerminationDate" = #{updatedAt,jdbcType=TIMESTAMP},
                "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE AND "Status" <> 2
            """)
    int terminateEmployee(@Param("id") String id, @Param("updatedAt") LocalDateTime updatedAt);

    @Select("""
            SELECT to_jsonb(row_data)::text FROM (
                SELECT e."Id" AS "id", e."EmployeeCode" AS "employeeCode", e."Name" AS "name",
                    e."Gender" AS "gender",
                    to_char(e."BirthDate", 'YYYY-MM-DD"T"HH24:MI:SS') AS "birthDate",
                    e."Phone" AS "phone", e."Email" AS "email", e."Address" AS "address",
                    e."DepartmentId" AS "departmentId", d."DepartmentName" AS "departmentName",
                    e."Position" AS "position",
                    to_char(e."HireDate", 'YYYY-MM-DD"T"HH24:MI:SS') AS "hireDate",
                    to_char(e."TerminationDate", 'YYYY-MM-DD"T"HH24:MI:SS') AS "terminationDate",
                    e."Status" AS "status", e."Remark" AS "remark"
                FROM "Employees" e
                LEFT JOIN "Departments" d ON d."Id" = e."DepartmentId"
                WHERE e."Id" = CAST(#{id} AS uuid) AND e."IsDeleted" = FALSE
            ) row_data
            """)
    String findEmployee(@Param("id") String id);

    @Select("""
            SELECT COUNT(1) FROM "Attendances"
            WHERE "EmployeeId" = CAST(#{employeeId} AS uuid)
              AND "AttendanceDate"::date = #{attendanceDate,jdbcType=DATE}
              AND "IsDeleted" = FALSE
            """)
    long countAttendanceOn(@Param("employeeId") String employeeId, @Param("attendanceDate") LocalDate attendanceDate);

    @Insert("""
            INSERT INTO "Attendances" (
                "Id", "AttendanceDate", "CheckInTime", "CreatedAt", "EmployeeId", "IsDeleted",
                "OvertimeHours", "Remark", "Status", "WorkHours")
            VALUES (
                CAST(#{id} AS uuid), #{attendanceDate,jdbcType=TIMESTAMP}, #{checkInTime,jdbcType=TIME},
                #{createdAt,jdbcType=TIMESTAMP}, CAST(#{employeeId} AS uuid), FALSE,
                0, '', #{status}, 0)
            """)
    int insertAttendance(
            @Param("id") String id,
            @Param("attendanceDate") LocalDateTime attendanceDate,
            @Param("checkInTime") LocalTime checkInTime,
            @Param("createdAt") LocalDateTime createdAt,
            @Param("employeeId") String employeeId,
            @Param("status") int status);

    @Select("""
            SELECT to_jsonb(row_data)::text FROM (
                SELECT CASE WHEN "CheckOutTime" IS NULL THEN 'open' ELSE 'closed' END AS "state",
                    to_char("CheckInTime", 'HH24:MI:SS') AS "checkInTime"
                FROM "Attendances"
                WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE
            ) row_data
            """)
    String attendanceState(@Param("id") String id);

    @Update("""
            UPDATE "Attendances"
            SET "CheckOutTime" = #{checkOutTime,jdbcType=TIME},
                "WorkHours" = #{workHours,jdbcType=NUMERIC},
                "OvertimeHours" = #{overtimeHours,jdbcType=NUMERIC},
                "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE AND "CheckOutTime" IS NULL
            """)
    int checkoutAttendance(
            @Param("id") String id,
            @Param("checkOutTime") LocalTime checkOutTime,
            @Param("workHours") BigDecimal workHours,
            @Param("overtimeHours") BigDecimal overtimeHours,
            @Param("updatedAt") LocalDateTime updatedAt);

    @Select("""
            SELECT to_jsonb(row_data)::text FROM (
                SELECT a."Id" AS "id", a."EmployeeId" AS "employeeId", e."Name" AS "employeeName",
                    to_char(a."AttendanceDate", 'YYYY-MM-DD"T"HH24:MI:SS') AS "attendanceDate",
                    to_char(a."CheckInTime", 'HH24:MI:SS') AS "checkInTime",
                    to_char(a."CheckOutTime", 'HH24:MI:SS') AS "checkOutTime",
                    a."Status" AS "status", a."WorkHours" AS "workHours",
                    a."OvertimeHours" AS "overtimeHours", a."Remark" AS "remark"
                FROM "Attendances" a
                LEFT JOIN "Employees" e ON e."Id" = a."EmployeeId"
                WHERE a."Id" = CAST(#{id} AS uuid) AND a."IsDeleted" = FALSE
            ) row_data
            """)
    String findAttendance(@Param("id") String id);

    @Insert("""
            INSERT INTO "Leaves" (
                "Id", "ApprovedBy", "CreatedAt", "Days", "EmployeeId", "EndDate", "IsDeleted",
                "Reason", "Remark", "StartDate", "Status", "Type")
            VALUES (
                CAST(#{id} AS uuid), '', #{createdAt,jdbcType=TIMESTAMP}, #{days,jdbcType=NUMERIC},
                CAST(#{employeeId} AS uuid), #{endDate,jdbcType=TIMESTAMP}, FALSE,
                COALESCE(#{reason}, ''), COALESCE(#{remark}, ''), #{startDate,jdbcType=TIMESTAMP}, 0, #{type})
            """)
    int insertLeave(
            @Param("id") String id,
            @Param("createdAt") LocalDateTime createdAt,
            @Param("days") BigDecimal days,
            @Param("employeeId") String employeeId,
            @Param("endDate") LocalDateTime endDate,
            @Param("reason") String reason,
            @Param("remark") String remark,
            @Param("startDate") LocalDateTime startDate,
            @Param("type") int type);

    @Select("""
            SELECT "Status" FROM "Leaves" WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE
            """)
    Integer leaveStatus(@Param("id") String id);

    @Update("""
            UPDATE "Leaves"
            SET "Status" = #{next}, "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE AND "Status" = #{expected}
            """)
    int updateLeaveStatus(
            @Param("id") String id,
            @Param("expected") int expected,
            @Param("next") int next,
            @Param("updatedAt") LocalDateTime updatedAt);

    @Update("""
            UPDATE "Leaves"
            SET "Status" = #{next},
                "ApprovedBy" = COALESCE(#{approvedBy}, ''),
                "ApprovalDate" = #{updatedAt,jdbcType=TIMESTAMP},
                "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE AND "Status" = #{expected}
            """)
    int decideLeave(
            @Param("id") String id,
            @Param("expected") int expected,
            @Param("next") int next,
            @Param("approvedBy") String approvedBy,
            @Param("updatedAt") LocalDateTime updatedAt);

    @Select("""
            SELECT to_jsonb(row_data)::text FROM (
                SELECT l."Id" AS "id", l."EmployeeId" AS "employeeId", e."Name" AS "employeeName",
                    l."Type" AS "type",
                    to_char(l."StartDate", 'YYYY-MM-DD"T"HH24:MI:SS') AS "startDate",
                    to_char(l."EndDate", 'YYYY-MM-DD"T"HH24:MI:SS') AS "endDate",
                    l."Days" AS "days", l."Status" AS "status", l."Reason" AS "reason",
                    l."Remark" AS "remark", l."ApprovedBy" AS "approvedBy",
                    to_char(l."ApprovalDate", 'YYYY-MM-DD"T"HH24:MI:SS') AS "approvalDate"
                FROM "Leaves" l
                LEFT JOIN "Employees" e ON e."Id" = l."EmployeeId"
                WHERE l."Id" = CAST(#{id} AS uuid) AND l."IsDeleted" = FALSE
            ) row_data
            """)
    String findLeave(@Param("id") String id);

    @Select("""
            SELECT COUNT(1) FROM "Leaves" l
            WHERE l."IsDeleted" = FALSE
              AND (CAST(#{employeeId,jdbcType=VARCHAR} AS varchar) IS NULL
                   OR l."EmployeeId" = CAST(#{employeeId,jdbcType=VARCHAR} AS uuid))
              AND (CAST(#{type,jdbcType=INTEGER} AS integer) IS NULL OR l."Type" = #{type,jdbcType=INTEGER})
              AND (CAST(#{status,jdbcType=INTEGER} AS integer) IS NULL OR l."Status" = #{status,jdbcType=INTEGER})
            """)
    long countLeaves(
            @Param("employeeId") String employeeId, @Param("type") Integer type, @Param("status") Integer status);

    @Select("""
            SELECT COALESCE(jsonb_agg(to_jsonb(page_row) ORDER BY page_row."startDate" DESC), '[]'::jsonb)::text
            FROM (
                SELECT l."Id" AS "id", l."EmployeeId" AS "employeeId", e."Name" AS "employeeName",
                    l."Type" AS "type",
                    to_char(l."StartDate", 'YYYY-MM-DD"T"HH24:MI:SS') AS "startDate",
                    to_char(l."EndDate", 'YYYY-MM-DD"T"HH24:MI:SS') AS "endDate",
                    l."Days" AS "days", l."Status" AS "status", l."Reason" AS "reason"
                FROM "Leaves" l
                LEFT JOIN "Employees" e ON e."Id" = l."EmployeeId"
                WHERE l."IsDeleted" = FALSE
                  AND (CAST(#{employeeId,jdbcType=VARCHAR} AS varchar) IS NULL
                       OR l."EmployeeId" = CAST(#{employeeId,jdbcType=VARCHAR} AS uuid))
                  AND (CAST(#{type,jdbcType=INTEGER} AS integer) IS NULL OR l."Type" = #{type,jdbcType=INTEGER})
                  AND (CAST(#{status,jdbcType=INTEGER} AS integer) IS NULL OR l."Status" = #{status,jdbcType=INTEGER})
                ORDER BY l."StartDate" DESC, l."Id"
                OFFSET #{offset} ROWS FETCH NEXT #{limit} ROWS ONLY
            ) page_row
            """)
    String selectLeaves(
            @Param("employeeId") String employeeId,
            @Param("type") Integer type,
            @Param("status") Integer status,
            @Param("offset") long offset,
            @Param("limit") int limit);

    @Insert("""
            INSERT INTO "SalaryRecords" (
                "Id", "Allowance", "BaseSalary", "CreatedAt", "Deduction", "EmployeeId", "HousingFund",
                "IncomeTax", "IsDeleted", "NetSalary", "OvertimePay", "PaymentDate", "PerformanceSalary",
                "Remark", "SalaryMonth", "SocialSecurity", "Status")
            VALUES (
                CAST(#{id} AS uuid), #{allowance,jdbcType=NUMERIC}, #{baseSalary,jdbcType=NUMERIC},
                #{createdAt,jdbcType=TIMESTAMP}, #{deduction,jdbcType=NUMERIC}, CAST(#{employeeId} AS uuid),
                #{housingFund,jdbcType=NUMERIC}, #{incomeTax,jdbcType=NUMERIC}, FALSE,
                #{netSalary,jdbcType=NUMERIC}, #{overtimePay,jdbcType=NUMERIC},
                #{paymentDate,jdbcType=TIMESTAMP}, #{performanceSalary,jdbcType=NUMERIC},
                COALESCE(#{remark}, ''), #{salaryMonth}, #{socialSecurity,jdbcType=NUMERIC}, 0)
            """)
    int insertSalary(
            @Param("id") String id,
            @Param("allowance") BigDecimal allowance,
            @Param("baseSalary") BigDecimal baseSalary,
            @Param("createdAt") LocalDateTime createdAt,
            @Param("deduction") BigDecimal deduction,
            @Param("employeeId") String employeeId,
            @Param("housingFund") BigDecimal housingFund,
            @Param("incomeTax") BigDecimal incomeTax,
            @Param("netSalary") BigDecimal netSalary,
            @Param("overtimePay") BigDecimal overtimePay,
            @Param("paymentDate") LocalDateTime paymentDate,
            @Param("performanceSalary") BigDecimal performanceSalary,
            @Param("remark") String remark,
            @Param("salaryMonth") String salaryMonth,
            @Param("socialSecurity") BigDecimal socialSecurity);

    @Select("""
            SELECT "Status" FROM "SalaryRecords"
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE
            """)
    Integer salaryStatus(@Param("id") String id);

    @Update("""
            UPDATE "SalaryRecords"
            SET "Status" = #{next}, "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE AND "Status" = #{expected}
            """)
    int updateSalaryStatus(
            @Param("id") String id,
            @Param("expected") int expected,
            @Param("next") int next,
            @Param("updatedAt") LocalDateTime updatedAt);

    @Update("""
            UPDATE "SalaryRecords"
            SET "Status" = 2,
                "PaymentDate" = #{updatedAt,jdbcType=TIMESTAMP},
                "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE AND "Status" = 1
            """)
    int paySalary(@Param("id") String id, @Param("updatedAt") LocalDateTime updatedAt);

    @Select("""
            SELECT to_jsonb(row_data)::text FROM (
                SELECT s."Id" AS "id", s."EmployeeId" AS "employeeId", e."Name" AS "employeeName",
                    s."SalaryMonth" AS "salaryMonth", s."BaseSalary" AS "baseSalary",
                    s."PerformanceSalary" AS "performanceSalary", s."OvertimePay" AS "overtimePay",
                    s."Allowance" AS "allowance", s."Deduction" AS "deduction",
                    s."SocialSecurity" AS "socialSecurity", s."HousingFund" AS "housingFund",
                    s."IncomeTax" AS "incomeTax", s."NetSalary" AS "netSalary",
                    to_char(s."PaymentDate", 'YYYY-MM-DD"T"HH24:MI:SS') AS "paymentDate",
                    s."Status" AS "status", s."Remark" AS "remark"
                FROM "SalaryRecords" s
                LEFT JOIN "Employees" e ON e."Id" = s."EmployeeId"
                WHERE s."Id" = CAST(#{id} AS uuid) AND s."IsDeleted" = FALSE
            ) row_data
            """)
    String findSalary(@Param("id") String id);

    @Select("""
            SELECT COUNT(1) FROM "SalaryRecords" s
            WHERE s."IsDeleted" = FALSE
              AND (CAST(#{employeeId,jdbcType=VARCHAR} AS varchar) IS NULL
                   OR s."EmployeeId" = CAST(#{employeeId,jdbcType=VARCHAR} AS uuid))
              AND (CAST(#{salaryMonth,jdbcType=VARCHAR} AS varchar) IS NULL OR s."SalaryMonth" = #{salaryMonth,jdbcType=VARCHAR})
              AND (CAST(#{status,jdbcType=INTEGER} AS integer) IS NULL OR s."Status" = #{status,jdbcType=INTEGER})
            """)
    long countSalaries(
            @Param("employeeId") String employeeId,
            @Param("salaryMonth") String salaryMonth,
            @Param("status") Integer status);

    @Select("""
            SELECT COALESCE(jsonb_agg(to_jsonb(page_row) ORDER BY page_row."salaryMonth" DESC), '[]'::jsonb)::text
            FROM (
                SELECT s."Id" AS "id", s."EmployeeId" AS "employeeId", e."Name" AS "employeeName",
                    s."SalaryMonth" AS "salaryMonth", s."BaseSalary" AS "baseSalary",
                    s."NetSalary" AS "netSalary",
                    to_char(s."PaymentDate", 'YYYY-MM-DD"T"HH24:MI:SS') AS "paymentDate",
                    s."Status" AS "status"
                FROM "SalaryRecords" s
                LEFT JOIN "Employees" e ON e."Id" = s."EmployeeId"
                WHERE s."IsDeleted" = FALSE
                  AND (CAST(#{employeeId,jdbcType=VARCHAR} AS varchar) IS NULL
                       OR s."EmployeeId" = CAST(#{employeeId,jdbcType=VARCHAR} AS uuid))
                  AND (CAST(#{salaryMonth,jdbcType=VARCHAR} AS varchar) IS NULL
                       OR s."SalaryMonth" = #{salaryMonth,jdbcType=VARCHAR})
                  AND (CAST(#{status,jdbcType=INTEGER} AS integer) IS NULL OR s."Status" = #{status,jdbcType=INTEGER})
                ORDER BY s."SalaryMonth" DESC, s."Id"
                OFFSET #{offset} ROWS FETCH NEXT #{limit} ROWS ONLY
            ) page_row
            """)
    String selectSalaries(
            @Param("employeeId") String employeeId,
            @Param("salaryMonth") String salaryMonth,
            @Param("status") Integer status,
            @Param("offset") long offset,
            @Param("limit") int limit);
}
