package com.ainativeerp.mapper.sales;

import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;

import com.ainativeerp.model.sales.entity.SalesSnapshot;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Result;
import org.apache.ibatis.annotations.Results;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;

@Mapper
public interface SalesSnapshotMapper {

    @Results(id = "salesSnapshot", value = {
            @Result(column = "id", property = "id", typeHandler = UuidStringTypeHandler.class),
            @Result(column = "statDate", property = "statDate"),
            @Result(column = "totalOrders", property = "totalOrders"),
            @Result(column = "totalOrderAmount", property = "totalOrderAmount"),
            @Result(column = "shippedOrders", property = "shippedOrders"),
            @Result(column = "completedOrders", property = "completedOrders"),
            @Result(column = "totalCustomers", property = "totalCustomers"),
            @Result(column = "newCustomers", property = "newCustomers"),
            @Result(column = "topProducts", property = "topProducts"),
            @Result(column = "salesTrend", property = "salesTrend"),
            @Result(column = "growthRate", property = "growthRate"),
            @Result(column = "createdAt", property = "createdAt"),
            @Result(column = "createdBy", property = "createdBy"),
            @Result(column = "updatedAt", property = "updatedAt"),
            @Result(column = "updatedBy", property = "updatedBy"),
            @Result(column = "isDeleted", property = "isDeleted")
    })
    @Select("""
            SELECT
                "Id" AS id,
                "StatDate" AS statDate,
                "TotalOrders" AS totalOrders,
                "TotalOrderAmount" AS totalOrderAmount,
                "ShippedOrders" AS shippedOrders,
                "CompletedOrders" AS completedOrders,
                "TotalCustomers" AS totalCustomers,
                "NewCustomers" AS newCustomers,
                "TopProducts" AS topProducts,
                "SalesTrend" AS salesTrend,
                "GrowthRate" AS growthRate,
                "CreatedAt" AS createdAt,
                "CreatedBy" AS createdBy,
                "UpdatedAt" AS updatedAt,
                "UpdatedBy" AS updatedBy,
                "IsDeleted" AS isDeleted
            FROM "SalesDashboards"
            ORDER BY "StatDate" DESC
            LIMIT 1
            """)
    SalesSnapshot selectLatest();

    class UuidStringTypeHandler extends BaseTypeHandler<UUID> {

        @Override
        public void setNonNullParameter(PreparedStatement ps, int index, UUID parameter, JdbcType jdbcType)
                throws SQLException {
            ps.setString(index, parameter.toString());
        }

        @Override
        public UUID getNullableResult(ResultSet rs, String columnName) throws SQLException {
            return parse(rs.getString(columnName));
        }

        @Override
        public UUID getNullableResult(ResultSet rs, int columnIndex) throws SQLException {
            return parse(rs.getString(columnIndex));
        }

        @Override
        public UUID getNullableResult(CallableStatement cs, int columnIndex) throws SQLException {
            return parse(cs.getString(columnIndex));
        }

        private static UUID parse(String value) {
            if (value == null || value.isBlank()) {
                return null;
            }
            return UUID.fromString(value);
        }
    }
}
