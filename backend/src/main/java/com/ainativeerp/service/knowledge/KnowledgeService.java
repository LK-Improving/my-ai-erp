package com.ainativeerp.service.knowledge;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.ainativeerp.model.tool.ToolIdentity;
import com.ainativeerp.service.tool.ToolPermissionGuard;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * 知识库状态查询与文档导入服务，对齐 .NET KnowledgeImportController 的返回形状，
 * 同时保持 Java S6 的独立集合（ERP_KNOWLEDGE_COLLECTION）、显式权限与租户 UUID 隔离边界。
 */
@Service
@Profile("postgres & sales-pilot")
public class KnowledgeService {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeService.class);
    private static final UUID EMPTY_TENANT = new UUID(0, 0);
    private static final int MAX_IMPORT_BATCH = 200;
    private static final int MAX_TITLE_CHARS = 200;
    private static final int MAX_CONTENT_CHARS = 4000;

    private static final List<ArticleInput> DEFAULT_ARTICLES = List.of(
            new ArticleInput(
                    "销售订单审批规范",
                    "销售订单创建后默认为草稿状态，需经业务员提交审批并由销售主管批准后方可进入履约确认。单笔金额超过 10 万元需附合同编号与回款账期说明。"),
            new ArticleInput(
                    "采购入库与验收流程",
                    "采购订单经审批通过后可发起采购入库。仓库收货时需核对供应商送货单、物料编码与实收数量，部分收货可分批建单，全部收货后订单自动关闭。"),
            new ArticleInput(
                    "库存安全预警与调拨制度",
                    "当仓库可用库存（在库数量减去已预留数量）低于产品安全库存阈值时触发库存预警。跨仓调拨需经发货与收货两步确认，盘点差异需审批后生成调整流水。"),
            new ArticleInput(
                    "员工考勤与请假管理办法",
                    "员工每日需按时完成签到与签退，当天重复签到将被系统拒绝。请假单提交后由部门负责人审批，已批准的请假单不可直接取消，需由人事变更处理。"),
            new ArticleInput(
                    "费用报销与发票开具指南",
                    "费用单草稿提交后进入待审批队列，审批通过后方可由财务标记付款。销售发票仅草稿状态允许开具，已全额收款的发票不可作废。"),
            new ArticleInput(
                    "生产工单与领料操作手册",
                    "生产订单下达后按 BOM 拆分领料单与车间工单。工单需依次执行开工、报工与完工，领料单仅草稿状态允许完成，已完成单据不可取消。"));

    private final KnowledgeVectorClient vectorClient;
    private final ToolPermissionGuard permissionGuard;

    public KnowledgeService(KnowledgeVectorClient vectorClient, ToolPermissionGuard permissionGuard) {
        this.vectorClient = vectorClient;
        this.permissionGuard = permissionGuard;
    }

    public StatusResult status(ToolIdentity identity) {
        String tenantId = requireAuthorizedTenant(identity, "Knowledge.Read", "查询知识库状态需要权限 [Knowledge.Read]");
        requireCollectionConfigured();
        try {
            long count = vectorClient.countTenantArticles(tenantId);
            return new StatusResult(count, vectorClient.collectionName());
        } catch (RuntimeException ex) {
            log.warn("[Knowledge] status failed for tenant={}", tenantId, ex);
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "知识库服务暂不可用，请稍后重试");
        }
    }

    public ImportResult importArticles(ToolIdentity identity, boolean clearFirst, List<ArticleInput> incoming) {
        String tenantId = requireAuthorizedTenant(identity, "Knowledge.Write", "导入知识库需要权限 [Knowledge.Write]");
        requireCollectionConfigured();

        List<ArticleInput> articles = normalizeArticles(incoming);
        long startedNanos = System.nanoTime();

        try {
            vectorClient.ensureCollection();
            if (clearFirst) {
                vectorClient.deleteTenantArticles(tenantId);
            }
        } catch (RuntimeException ex) {
            log.warn("[Knowledge] prepare collection failed for tenant={}", tenantId, ex);
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "知识库服务暂不可用，请稍后重试");
        }

        int batchSize = vectorClient.batchSize();
        int imported = 0;
        int failed = 0;
        for (int i = 0; i < articles.size(); i += batchSize) {
            List<ArticleInput> slice = articles.subList(i, Math.min(i + batchSize, articles.size()));
            List<KnowledgeVectorClient.UpsertPoint> points = new ArrayList<>(slice.size());
            for (ArticleInput article : slice) {
                try {
                    List<Double> vector = vectorClient.embed(article.title() + "\n" + article.content());
                    String pointId = deterministicPointId(tenantId, article.title());
                    points.add(new KnowledgeVectorClient.UpsertPoint(
                            pointId, vector, article.title(), article.content()));
                } catch (RuntimeException ex) {
                    failed++;
                    log.warn("[Knowledge] embed failed for title={} tenant={}", article.title(), tenantId);
                }
            }
            if (!points.isEmpty()) {
                try {
                    vectorClient.upsertArticles(tenantId, points);
                    imported += points.size();
                } catch (RuntimeException ex) {
                    failed += points.size();
                    log.warn("[Knowledge] upsert batch failed for tenant={}", tenantId, ex);
                }
            }
        }

        long totalInDatabase;
        try {
            totalInDatabase = vectorClient.countTenantArticles(tenantId);
        } catch (RuntimeException ex) {
            log.warn("[Knowledge] count after import failed for tenant={}", tenantId, ex);
            totalInDatabase = imported;
        }

        double elapsedSeconds = BigDecimal.valueOf((System.nanoTime() - startedNanos) / 1_000_000_000.0)
                .setScale(1, RoundingMode.HALF_UP)
                .doubleValue();
        String message = String.format(
                "导入完成：成功 %d 条，失败 %d 条，数据库共 %d 条",
                imported, failed, totalInDatabase);
        return new ImportResult(failed == 0, imported, failed, totalInDatabase, elapsedSeconds, message);
    }

    private String requireAuthorizedTenant(ToolIdentity identity, String permission, String deniedMessage) {
        if (!permissionGuard.hasExplicitPermissions(identity, List.of(permission))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, deniedMessage);
        }
        String rawTenant = identity == null ? null : identity.tenantId();
        UUID tenant = rawTenant != null && rawTenant.matches("(?i)[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}")
                ? UUID.fromString(rawTenant)
                : null;
        if (tenant == null || EMPTY_TENANT.equals(tenant)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "知识库操作需要有效的租户身份");
        }
        return tenant.toString();
    }

    private void requireCollectionConfigured() {
        if (!vectorClient.isCollectionConfigured()) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE, "知识文档集合未配置（请设置 ERP_KNOWLEDGE_COLLECTION）");
        }
    }

    private static List<ArticleInput> normalizeArticles(List<ArticleInput> incoming) {
        if (incoming == null || incoming.isEmpty()) {
            return DEFAULT_ARTICLES;
        }
        if (incoming.size() > MAX_IMPORT_BATCH) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "单次最多导入 " + MAX_IMPORT_BATCH + " 条知识文档");
        }
        List<ArticleInput> normalized = new ArrayList<>(incoming.size());
        for (int i = 0; i < incoming.size(); i++) {
            ArticleInput item = incoming.get(i);
            String title = item == null || item.title() == null ? "" : item.title().strip();
            String content = item == null || item.content() == null ? "" : item.content().strip();
            if (title.isEmpty() || title.length() > MAX_TITLE_CHARS) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST, "第 " + (i + 1) + " 条文档标题必须为 1–" + MAX_TITLE_CHARS + " 字符");
            }
            if (content.isEmpty() || content.length() > MAX_CONTENT_CHARS) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST, "第 " + (i + 1) + " 条文档内容必须为 1–" + MAX_CONTENT_CHARS + " 字符");
            }
            normalized.add(new ArticleInput(title, content));
        }
        return normalized;
    }

    private static String deterministicPointId(String tenantId, String title) {
        byte[] seed = (tenantId + ":" + KnowledgeVectorClient.ARTICLE_TYPE + ":" + title)
                .getBytes(StandardCharsets.UTF_8);
        return UUID.nameUUIDFromBytes(seed).toString();
    }

    public record ArticleInput(String title, String content) {
    }

    public record StatusResult(long totalDocuments, String collection) {
    }

    public record ImportResult(
            boolean success,
            int imported,
            int failed,
            long totalInDatabase,
            double elapsedSeconds,
            String message) {
    }
}
