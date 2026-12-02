package com.ainativeerp.service.exchange;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import com.ainativeerp.exception.ExchangeFailures;
import com.ainativeerp.security.SalesPilotAllowList;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ExchangeServiceTest {

    private static final String USER = "admin";
    private static final String TENANT = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";

    private ExchangeService service;
    private ObjectMapper json;

    @BeforeEach
    void setUp() {
        json = new ObjectMapper();
        service = new ExchangeService(SalesPilotAllowList.parse(USER + "@" + TENANT));
    }

    @Test
    void exportIsAnEmptyWorkbookAndImportDoesNotClaimRows() throws Exception {
        ObjectNode body = json.createObjectNode().put("fileName", "orders").put("sheetName", "Orders");
        String xml = sheet(service.export(USER, TENANT, body));
        assertThat(xml).contains("sheetData").doesNotContain("<row");
        assertThat(workbook(service.export(USER, TENANT, body))).contains("name=\"Orders\"");
        assertThat(service.exportFileName(body)).isEqualTo("orders.xlsx");
        assertThat(service.importFile(USER, TENANT, false, 0).message()).isEqualTo("请选择要导入的文件");
        assertThat(service.importFile(USER, TENANT, true, 12).accepted()).isTrue();
    }

    @Test
    void templatesUseTheDotNetColumns() throws Exception {
        assertThat(sheet(service.template(USER, TENANT, "Product"))).contains("产品名称", "SKU", "价格");
        assertThat(sheet(service.template(USER, TENANT, "supplier"))).contains("供应商名称");
        assertThat(sheet(service.template(USER, TENANT, "salesorder"))).contains("订单号", "单价");
        assertThat(sheet(service.template(USER, TENANT, "other"))).contains("字段1");
        assertThat(ExchangeService.templateFileName("product")).isEqualTo("product导入模板.xlsx");
    }

    @Test
    void aSheetNameExcelWouldRejectIsABadRequest() {
        ObjectNode body = json.createObjectNode().put("sheetName", "bad/name");
        assertThatThrownBy(() -> service.export(USER, TENANT, body))
                .isInstanceOf(ExchangeFailures.BadRequest.class)
                .hasMessage("工作表名称无效");
        assertThatThrownBy(() -> service.export("other", TENANT, json.createObjectNode()))
                .isInstanceOf(ExchangeFailures.AccessDenied.class);
    }

    private static String sheet(byte[] xlsx) throws Exception {
        return entry(xlsx, "xl/worksheets/sheet1.xml");
    }

    private static String workbook(byte[] xlsx) throws Exception {
        return entry(xlsx, "xl/workbook.xml");
    }

    private static String entry(byte[] xlsx, String name) throws Exception {
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(xlsx), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (name.equals(entry.getName())) {
                    return new String(zip.readAllBytes(), StandardCharsets.UTF_8);
                }
            }
        }
        throw new AssertionError(name);
    }
}
