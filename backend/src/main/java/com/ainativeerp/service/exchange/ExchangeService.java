package com.ainativeerp.service.exchange;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import com.ainativeerp.exception.ExchangeFailures;
import com.ainativeerp.security.SalesPilotAllowList;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration(proxyBeanMethods = false)
@Profile("postgres & sales-pilot & master-data-pilot")
class ExchangeConfiguration {

    @Bean
    ExchangeService exchangeService(SalesPilotAllowList allowList) {
        return new ExchangeService(allowList);
    }
}

public class ExchangeService {

    public static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    private final SalesPilotAllowList allowList;

    public ExchangeService(SalesPilotAllowList allowList) {
        this.allowList = allowList;
    }

    public byte[] export(String username, String tenantId, JsonNode body) {
        authorize(username, tenantId);
        JsonNode node = body == null || body.isNull() ? null : body;
        if (node != null && !node.isObject()) {
            throw new ExchangeFailures.BadRequest("请求体必须是 JSON 对象");
        }
        String sheet = text(node, "sheetName");
        return workbook(sheet == null ? "Sheet1" : sheet, List.of(), List.of());
    }

    public String exportFileName(JsonNode body) {
        String name = text(body, "fileName");
        return (name == null ? "export" : name) + ".xlsx";
    }

    public ImportResult importFile(String username, String tenantId, boolean present, long length) {
        authorize(username, tenantId);
        if (!present || length == 0) {
            return ImportResult.EMPTY;
        }
        return ImportResult.ACCEPTED;
    }

    public byte[] template(String username, String tenantId, String dataType) {
        authorize(username, tenantId);
        String kind = dataType == null ? "" : dataType.toLowerCase(java.util.Locale.ROOT);
        List<String> headers;
        List<Cell> row;
        switch (kind) {
            case "product" -> {
                headers = List.of("产品名称", "SKU", "分类", "价格", "库存");
                row = List.of(Cell.text(""), Cell.text(""), Cell.text(""), Cell.number("0"), Cell.number("0"));
            }
            case "customer", "supplier" -> {
                headers = List.of(kind.equals("customer") ? "客户名称" : "供应商名称", "联系人", "电话", "邮箱", "地址");
                row = List.of(Cell.text(""), Cell.text(""), Cell.text(""), Cell.text(""), Cell.text(""));
            }
            case "salesorder" -> {
                headers = List.of("订单号", "客户名称", "产品", "数量", "单价");
                row = List.of(Cell.text(""), Cell.text(""), Cell.text(""), Cell.number("0"), Cell.number("0"));
            }
            default -> {
                headers = List.of("字段1", "字段2", "字段3");
                row = List.of(Cell.text(""), Cell.text(""), Cell.text(""));
            }
        }
        return workbook(dataType + "导入模板", headers, row);
    }

    public static String templateFileName(String dataType) {
        return dataType + "导入模板.xlsx";
    }

    private void authorize(String username, String tenantId) {
        if (!allowList.permits(username, tenantId)) {
            throw new ExchangeFailures.AccessDenied();
        }
    }

    private static String text(JsonNode node, String name) {
        if (node == null || node.isNull() || !node.isObject()) {
            return null;
        }
        JsonNode value = node.get(name);
        if (value == null || value.isNull()) {
            return null;
        }
        String text = value.asText();
        return text.isEmpty() ? null : text;
    }

    static byte[] workbook(String sheetName, List<String> headers, List<Cell> row) {
        if (sheetName == null || sheetName.isBlank() || sheetName.length() > 31
                || sheetName.chars().anyMatch(ch -> "\\/?*[]:".indexOf(ch) >= 0)) {
            throw new ExchangeFailures.BadRequest("工作表名称无效");
        }
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (ZipOutputStream zip = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
                entry(zip, "[Content_Types].xml", contentTypes());
                entry(zip, "_rels/.rels", rootRels());
                entry(zip, "xl/workbook.xml", workbookXml(sheetName));
                entry(zip, "xl/_rels/workbook.xml.rels", workbookRels());
                entry(zip, "xl/worksheets/sheet1.xml", sheetXml(headers, row));
            }
            return bytes.toByteArray();
        } catch (ExchangeFailures.BadRequest ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("xlsx", ex);
        }
    }

    private static void entry(ZipOutputStream zip, String name, String xml) throws Exception {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(xml.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static String contentTypes() {
        return """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                <Default Extension="xml" ContentType="application/xml"/>
                <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
                <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
                </Types>
                """;
    }

    private static String rootRels() {
        return """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
                </Relationships>
                """;
    }

    private static String workbookXml(String sheetName) {
        return """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                <sheets><sheet name="%s" sheetId="1" r:id="rId1"/></sheets>
                </workbook>
                """.formatted(xml(sheetName));
    }

    private static String workbookRels() {
        return """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
                </Relationships>
                """;
    }

    private static String sheetXml(List<String> headers, List<Cell> row) {
        StringBuilder xml = new StringBuilder();
        xml.append("""
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>
                """);
        if (!headers.isEmpty()) {
            xml.append("<row r=\"1\">");
            for (int i = 0; i < headers.size(); i++) {
                xml.append("<c r=\"").append(column(i)).append("1\" t=\"inlineStr\"><is><t>")
                        .append(xml(headers.get(i))).append("</t></is></c>");
            }
            xml.append("</row>");
        }
        if (!row.isEmpty()) {
            xml.append("<row r=\"2\">");
            for (int i = 0; i < row.size(); i++) {
                Cell cell = row.get(i);
                xml.append("<c r=\"").append(column(i)).append("2\"");
                if (cell.number()) {
                    xml.append("><v>").append(xml(cell.value())).append("</v></c>");
                } else {
                    xml.append(" t=\"inlineStr\"><is><t>").append(xml(cell.value())).append("</t></is></c>");
                }
            }
            xml.append("</row>");
        }
        xml.append("</sheetData></worksheet>");
        return xml.toString();
    }

    private static String column(int index) {
        return String.valueOf((char) ('A' + index));
    }

    private static String xml(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    public record ImportResult(boolean accepted, String message, int status) {

        static final ImportResult EMPTY = new ImportResult(false, "请选择要导入的文件", 400);
        static final ImportResult ACCEPTED = new ImportResult(true, "导入成功", 200);
    }

    record Cell(String value, boolean number) {

        static Cell text(String value) {
            return new Cell(value, false);
        }

        static Cell number(String value) {
            return new Cell(value, true);
        }
    }
}
