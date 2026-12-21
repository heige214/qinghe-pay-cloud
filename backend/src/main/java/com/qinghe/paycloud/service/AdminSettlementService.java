package com.qinghe.paycloud.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.qinghe.paycloud.auth.AuthContext;
import com.qinghe.paycloud.common.AuditService;
import com.qinghe.paycloud.common.BizException;
import com.qinghe.paycloud.common.ErrorCode;
import com.qinghe.paycloud.common.TimeUtil;
import com.qinghe.paycloud.dto.AdminSettlementDtos.*;
import com.qinghe.paycloud.entity.*;
import com.qinghe.paycloud.mapper.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * 05 清结算后台业务（四化方案：规则字典化/字段派生化/状态映射化/资金闭环化）。
 * 全部新增逻辑，不碰 accounts/account_ledger、不复用 04 的 creditAccount，与 04 零文件交集。
 * 金额一律分；租户由 TenantLineInnerInterceptor 注入；分页用 selectList + 内存分页。
 */
@Service
public class AdminSettlementService {

    private static final List<SubjectRuleVo> SUBJECT_RULES = List.of(
            new SubjectRuleVo("CHAIN_STORE", "连锁门店", "T1", "09:00", false),
            new SubjectRuleVo("SUB_MERCHANT", "平台子商户", "T0", "22:30", false),
            new SubjectRuleVo("HQ", "集团总部", "WEEKLY", "周一 10:00", false),
            new SubjectRuleVo("CORPORATE", "对公账户", "MONTHLY", "手动触发", true)
    );
    private static final Map<String, String> DIFF_LABEL = Map.of(
            "LONG", "渠道长款", "SHORT", "平台短款", "FEE", "手续费差异");

    private final SettlementRuleMapper ruleMapper;
    private final SettlementBatchMapper batchMapper;
    private final SettlementItemMapper itemMapper;
    private final ReconciliationBatchMapper reconBatchMapper;
    private final ReconciliationDiffMapper diffMapper;
    private final AuditLogMapper auditMapper;
    private final AuditService auditService;
    private final AccountMapper accountMapper;
    private final StoreMapper storeMapper;

    /** 导出任务内存态（演示可接受，重启失效）。 */
    private final Map<String, ExportTask> exportTasks = new ConcurrentHashMap<>();

    public AdminSettlementService(SettlementRuleMapper ruleMapper, SettlementBatchMapper batchMapper,
                                  SettlementItemMapper itemMapper, ReconciliationBatchMapper reconBatchMapper,
                                  ReconciliationDiffMapper diffMapper, AuditLogMapper auditMapper,
                                  AuditService auditService, AccountMapper accountMapper, StoreMapper storeMapper) {
        this.ruleMapper = ruleMapper;
        this.batchMapper = batchMapper;
        this.itemMapper = itemMapper;
        this.reconBatchMapper = reconBatchMapper;
        this.diffMapper = diffMapper;
        this.auditMapper = auditMapper;
        this.auditService = auditService;
        this.accountMapper = accountMapper;
        this.storeMapper = storeMapper;
    }

    // ==================== F6/F7/F8 结算规则 ====================

    public RuleVo rule() {
        List<SettlementRule> all = ruleMapper.selectList(null);
        if (all.isEmpty()) return new RuleVo(null, "T1", "09:00:00", 0L, 1, SUBJECT_RULES);
        SettlementRule r = all.get(0);
        return new RuleVo(r.getId(), r.getCycle(), r.getCutoffTime() == null ? null : r.getCutoffTime().format(DateTimeFormatter.ofPattern("HH:mm:ss")),
                r.getMinAmount(), r.getStatus(), SUBJECT_RULES);
    }

    @Transactional
    public RuleVo editRule(RuleEditReq req) {
        if (req.cycle() == null || !List.of("T0", "T1", "WEEKLY", "MONTHLY").contains(req.cycle().trim().toUpperCase()))
            throw new BizException(ErrorCode.BAD_REQUEST, "周期须为 T0/T1/WEEKLY/MONTHLY");
        if (req.minAmount() != null && req.minAmount() < 0) throw new BizException(ErrorCode.BAD_REQUEST, "最低结算金额非负（分）");
        List<SettlementRule> all = ruleMapper.selectList(null);
        SettlementRule r = all.isEmpty() ? new SettlementRule() : all.get(0);
        if (r.getId() == null) { r.setId(newId("SR")); r.setCreatedAt(LocalDateTime.now()); ruleMapper.insert(r); }
        r.setCycle(req.cycle().trim().toUpperCase());
        r.setCutoffTime(parseTime(req.cutoffTime()));
        r.setMinAmount(req.minAmount() == null ? 0L : req.minAmount());
        r.setStatus(req.status() == null ? 1 : req.status());
        ruleMapper.updateById(r);
        auditService.record("SETTLEMENT_RULE_EDIT", "settlement_rule", r.getId(),
                Map.of("cycle", r.getCycle(), "minAmount", r.getMinAmount()));
        return rule();
    }

    // ==================== F1/F2 批次列表 / 明细 ====================

    public PageVo<BatchVo> batches(String status, String periodEnd, String cycle, Integer page, Integer pageSize) {
        LambdaQueryWrapper<SettlementBatch> w = new LambdaQueryWrapper<>();
        if (notBlank(status)) w.eq(SettlementBatch::getStatus, status.trim().toUpperCase());
        if (notBlank(periodEnd)) {
            try { w.le(SettlementBatch::getPeriodEnd, LocalDate.parse(periodEnd.trim())); }
            catch (Exception e) { throw new BizException(ErrorCode.BAD_REQUEST, "period_end 须为 yyyy-MM-dd"); }
        }
        w.orderByDesc(SettlementBatch::getPeriodEnd).orderByDesc(SettlementBatch::getCreatedAt);
        List<SettlementBatch> all = ruleFiltered(w, cycle);
        List<SettlementBatch> rows = page(all, page, pageSize);
        Map<String, String> subjects = subjectByBatch();
        Map<String, Integer> counts = itemCounts();
        Map<String, String> arrived = arrivedTimes();
        return new PageVo<>(rows.stream().map(b -> toBatchVo(b, subjects, counts, arrived)).toList(), all.size());
    }

    public PageVo<ItemVo> items(String batchId, String storeId, Integer page, Integer pageSize) {
        if (!notBlank(batchId)) throw new BizException(ErrorCode.BAD_REQUEST, "batch_id 不能为空");
        LambdaQueryWrapper<SettlementItem> w = new LambdaQueryWrapper<SettlementItem>()
                .eq(SettlementItem::getBatchId, batchId.trim());
        if (notBlank(storeId)) w.eq(SettlementItem::getStoreId, storeId.trim());
        w.orderByAsc(SettlementItem::getCreatedAt);
        List<SettlementItem> all = itemMapper.selectList(w);
        List<SettlementItem> rows = page(all, page, pageSize);
        Map<String, String> accountNames = accountNames();
        Map<String, String> storeNames = storeNames();
        return new PageVo<>(rows.stream().map(i -> toItemVo(i, accountNames, storeNames)).toList(), all.size());
    }

    // ==================== F3/F8 批次生成（幂等）====================

    @Transactional
    public BatchVo generateBatch(BatchCreateReq req) {
        if (req == null || !notBlank(req.subjectType()))
            throw new BizException(ErrorCode.BAD_REQUEST, "subjectType 不能为空");
        SubjectRuleVo subject = SUBJECT_RULES.stream()
                .filter(s -> s.subjectType().equalsIgnoreCase(req.subjectType().trim()))
                .findFirst().orElseThrow(() -> new BizException(ErrorCode.BAD_REQUEST, "未知结算主体类型"));
        LocalDate end = req.periodEnd() == null ? LocalDate.now() : parseDate(req.periodEnd());
        LocalDate start = req.periodStart() == null ? end.minusDays(1) : parseDate(req.periodStart());
        String batchNo = "SET-" + end.format(DateTimeFormatter.ofPattern("yyyyMMdd")) + "-" + subject.subjectType();
        // 幂等：同 period + 主体不重复生成（业务层先查后写 + 唯一键兜底）
        List<SettlementBatch> exists = batchMapper.selectList(new LambdaQueryWrapper<SettlementBatch>()
                .eq(SettlementBatch::getBatchNo, batchNo));
        if (!exists.isEmpty()) return toBatchVo(exists.get(0), subjectByBatch(), itemCounts(), arrivedTimes());

        SettlementBatch b = new SettlementBatch();
        b.setId(newId("SB"));
        b.setBatchNo(batchNo);
        b.setPeriodStart(start);
        b.setPeriodEnd(end);
        b.setStatus("PENDING");
        b.setTotalAmount(0L);
        b.setTotalFee(0L);
        b.setCreatedAt(LocalDateTime.now());
        batchMapper.insert(b);
        auditService.record("SETTLEMENT_BATCH_CREATE", "settlement_batch", b.getId(),
                Map.of("batchNo", batchNo, "subject", subject.subjectName()));
        return toBatchVo(b, subjectByBatch(), itemCounts(), arrivedTimes());
    }

    /** 定时批次：按规则 cycle + cutoff_time 触发；T1 每日 09:00 / T0 每日 22:30（演示：每 5 分钟扫描一次，同 period 幂等）。 */
    @Scheduled(fixedDelayString = "${settlement.batch-interval-ms:300000}")
    public void scheduledBatch() {
        try {
            LocalDate yesterday = LocalDate.now().minusDays(1);
            generateBatch(new BatchCreateReq("CHAIN_STORE", yesterday.toString(), yesterday.toString(), null));
            generateBatch(new BatchCreateReq("SUB_MERCHANT", yesterday.toString(), yesterday.toString(), null));
        } catch (Exception ignored) { /* 下一轮重试；幂等保证不重复 */ }
    }

    // ==================== F4/F5 到账 / 确认代发 ====================

    @Transactional
    public BatchVo arrive(String id) {
        SettlementBatch b = requireBatch(id);
        if ("PAID".equals(b.getStatus())) throw new BizException(ErrorCode.BAD_REQUEST, "批次已到账，不可重复操作");
        b.setStatus("PAID");
        b.setConfirmedBy(currentUserId());
        batchMapper.updateById(b);
        // 资金闭环：只推进状态 + 写审计，不碰 account_ledger / accounts.balance
        auditService.record("SETTLEMENT_CONFIRM", "settlement_batch", b.getId(),
                Map.of("batchNo", b.getBatchNo(), "status", "PAID", "amount", b.getTotalAmount()));
        return toBatchVo(b, subjectByBatch(), itemCounts(), arrivedTimes());
    }

    // ==================== F9/F10/F11 对账 ====================

    @Transactional
    public ReconBatchVo reconcile(ReconcileReq req) {
        if (req == null || !notBlank(req.statDate())) throw new BizException(ErrorCode.BAD_REQUEST, "stat_date 不能为空");
        LocalDate statDate = parseDate(req.statDate());
        String channelId = req.channelId();
        String batchNo = "RC-" + statDate.format(DateTimeFormatter.ofPattern("yyyyMMdd")) + "-" + (channelId == null ? "ALL" : channelId);
        List<ReconciliationBatch> exists = reconBatchMapper.selectList(
                new LambdaQueryWrapper<ReconciliationBatch>().eq(ReconciliationBatch::getStatDate, statDate)
                        .eq(ReconciliationBatch::getChannelId, channelId));
        if (!exists.isEmpty()) return toReconBatchVo(exists.get(0));

        ReconciliationBatch b = new ReconciliationBatch();
        b.setId(newId("RB"));
        b.setStatDate(statDate);
        b.setChannelId(channelId);
        b.setPlatformAmount(0L);
        b.setChannelAmount(0L);
        b.setDiffCount(0);
        b.setStatus("PENDING");
        b.setCreatedAt(LocalDateTime.now());
        reconBatchMapper.insert(b);
        auditService.record("RECONCILE_CREATE", "reconciliation_batch", b.getId(),
                Map.of("statDate", statDate.toString(), "channelId", channelId));
        return toReconBatchVo(b);
    }

    public PageVo<ReconBatchVo> reconBatches(String statDate, String channelId, Integer page, Integer pageSize) {
        LambdaQueryWrapper<ReconciliationBatch> w = new LambdaQueryWrapper<>();
        if (notBlank(statDate)) {
            try { w.eq(ReconciliationBatch::getStatDate, LocalDate.parse(statDate.trim())); }
            catch (Exception e) { throw new BizException(ErrorCode.BAD_REQUEST, "stat_date 须为 yyyy-MM-dd"); }
        }
        if (notBlank(channelId)) w.eq(ReconciliationBatch::getChannelId, channelId.trim());
        w.orderByDesc(ReconciliationBatch::getStatDate);
        List<ReconciliationBatch> all = reconBatchMapper.selectList(w);
        List<ReconciliationBatch> rows = page(all, page, pageSize);
        return new PageVo<>(rows.stream().map(this::toReconBatchVo).toList(), all.size());
    }

    public PageVo<DiffVo> diffs(String batchId, String diffType, String handleStatus, Integer page, Integer pageSize) {
        LambdaQueryWrapper<ReconciliationDiff> w = new LambdaQueryWrapper<>();
        if (notBlank(batchId)) w.eq(ReconciliationDiff::getBatchId, batchId.trim());
        if (notBlank(diffType)) w.eq(ReconciliationDiff::getDiffType, diffType.trim().toUpperCase());
        if (notBlank(handleStatus)) w.eq(ReconciliationDiff::getHandleStatus, handleStatus.trim().toUpperCase());
        else w.eq(ReconciliationDiff::getHandleStatus, "PENDING"); // 默认只列待处理
        w.orderByDesc(ReconciliationDiff::getCreatedAt);
        List<ReconciliationDiff> all = diffMapper.selectList(w);
        List<ReconciliationDiff> rows = page(all, page, pageSize);
        Map<String, String> channelNames = channelNames();
        return new PageVo<>(rows.stream().map(d -> toDiffVo(d, channelNames)).toList(), all.size());
    }

    @Transactional
    public DiffVo handleDiff(String id, DiffHandleReq req) {
        ReconciliationDiff d = diffMapper.selectById(id);
        if (d == null) throw new BizException(ErrorCode.NOT_FOUND, "对账差异不存在");
        if (req == null || !"HANDLED".equalsIgnoreCase(req.handleStatus() == null ? "" : req.handleStatus().trim()))
            throw new BizException(ErrorCode.BAD_REQUEST, "handle_status 须为 HANDLED");
        d.setHandleStatus("HANDLED");
        d.setHandledBy(currentUserId());
        d.setRemark(req.remark());
        diffMapper.updateById(d);
        auditService.record("RECONCILE_DIFF_HANDLE", "reconciliation_diff", d.getId(),
                Map.of("orderNo", d.getOrderNo(), "diffType", d.getDiffType(), "remark", d.getRemark()));
        return toDiffVo(d, channelNames());
    }

    // ==================== F12 导出（内存任务）====================

    public ExportTaskVo createExport(ExportReq req) {
        if (req == null || !List.of("RECONCILIATION", "SETTLEMENT_ITEMS").contains(req.type() == null ? "" : req.type().trim()))
            throw new BizException(ErrorCode.BAD_REQUEST, "type 须为 RECONCILIATION/SETTLEMENT_ITEMS");
        String taskId = newId("EX");
        ExportTask task = new ExportTask(taskId, req.type(), "PENDING", null, LocalDateTime.now(), req);
        exportTasks.put(taskId, task);
        // 演示：同步生成下载链接（数据量小），大场景可 @Async 分批
        task.status = "SUCCESS";
        task.downloadUrl = "/api/v1/settlement/exports/" + taskId + "/download?type=" + req.type();
        return toExportVo(task);
    }

    public ExportTaskVo exportStatus(String taskId) {
        ExportTask t = exportTasks.get(taskId);
        if (t == null) throw new BizException(ErrorCode.NOT_FOUND, "导出任务不存在或已过期（内存态重启失效）");
        return toExportVo(t);
    }

    /** 生成导出 CSV 文本（前端 Blob 下载）。带 UTF-8 BOM，Excel 打开中文不乱码。 */
    public String exportCsv(String taskId, String type) {
        ExportTask t = taskId == null ? null : exportTasks.get(taskId);
        if (t == null) throw new BizException(ErrorCode.NOT_FOUND, "导出任务不存在或已过期（内存态重启失效）");
        String kind = type == null ? t.type : type;
        ExportReq filter = t.req; // 导出跟随创建时的筛选条件
        StringBuilder sb = new StringBuilder("\ufeff"); // BOM
        if ("SETTLEMENT_ITEMS".equalsIgnoreCase(kind)) {
            sb.append("批次号,结算主体,账户,门店,应结金额(元),手续费(元),实结金额(元),状态\n");
            Map<String, String> subjects = subjectByBatch();
            Map<String, String> accounts = accountNames();
            Map<String, String> stores = storeNames();
            Map<String, String> batchNos = batchMapper.selectList(null).stream().collect(Collectors.toMap(
                    SettlementBatch::getId, SettlementBatch::getBatchNo, (a, b) -> a));
            LambdaQueryWrapper<SettlementItem> iw = new LambdaQueryWrapper<>();
            if (filter != null && notBlank(filter.batchId())) iw.eq(SettlementItem::getBatchId, filter.batchId().trim());
            if (filter != null && notBlank(filter.status())) iw.eq(SettlementItem::getStatus, filter.status().trim().toUpperCase());
            for (SettlementItem i : itemMapper.selectList(iw)) {
                sb.append(csv(batchNos.getOrDefault(i.getBatchId(), "") + "/" + subjects.getOrDefault(i.getBatchId(), "")))
                  .append(csv(accounts.getOrDefault(i.getAccountId(), i.getAccountId())))
                  .append(csv(stores.getOrDefault(i.getStoreId(), i.getStoreId() == null ? "" : i.getStoreId())))
                  .append(yuan(i.getDueAmount())).append(',').append(yuan(i.getFeeAmount())).append(',')
                  .append(yuan(i.getSplitAmount())).append(',').append(csvLast(i.getStatus())).append('\n');
            }
        } else { // RECONCILIATION 对账单：对账批次 + 差异
            sb.append("统计日期,渠道,平台金额(元),渠道金额(元),差异笔数,状态\n");
            for (ReconciliationBatch b : reconBatchMapper.selectList(null)) {
                sb.append(csv(b.getStatDate() == null ? "" : b.getStatDate().toString()))
                  .append(csv(b.getChannelId() == null ? "ALL" : b.getChannelId()))
                  .append(yuan(b.getPlatformAmount())).append(',').append(yuan(b.getChannelAmount())).append(',')
                  .append(b.getDiffCount() == null ? 0 : b.getDiffCount()).append(',').append(csvLast(b.getStatus())).append('\n');
            }
            sb.append("\n差异明细\n订单号,差异类型,平台金额(元),渠道金额(元),差额(元),处理状态,备注\n");
            LambdaQueryWrapper<ReconciliationDiff> dw = new LambdaQueryWrapper<>();
            if (filter != null && notBlank(filter.diffType())) dw.eq(ReconciliationDiff::getDiffType, filter.diffType().trim().toUpperCase());
            if (filter != null && notBlank(filter.status())) dw.eq(ReconciliationDiff::getHandleStatus, filter.status().trim().toUpperCase());
            for (ReconciliationDiff d : diffMapper.selectList(dw)) {
                long diff = (d.getPlatformAmount() == null ? 0 : d.getPlatformAmount())
                        - (d.getChannelAmount() == null ? 0 : d.getChannelAmount());
                sb.append(csv(d.getOrderNo()))
                  .append(csv(DIFF_LABEL.getOrDefault(d.getDiffType(), d.getDiffType())))
                  .append(yuan(d.getPlatformAmount())).append(',').append(yuan(d.getChannelAmount())).append(',')
                  .append(yuan(diff)).append(',').append(csv(d.getHandleStatus()))
                  .append(csvLast(d.getRemark())).append('\n');
            }
        }
        return sb.toString();
    }

    private static String yuan(Long fen) { return String.format("%.2f", (fen == null ? 0 : fen) / 100.0); }
    private static String csv(String v) { return "\"" + (v == null ? "" : v.replace("\"", "\"\"")) + "\","; }
    private static String csvLast(String v) { return "\"" + (v == null ? "" : v.replace("\"", "\"\"")) + "\""; }

    // ==================== F13 指标 ====================

    public OverviewVo overview() {
        LocalDateTime todayStart = LocalDate.now().atStartOfDay();
        List<SettlementBatch> all = batchMapper.selectList(null);
        long todaySettled = all.stream()
                .filter(b -> "PAID".equals(b.getStatus()) && b.getCreatedAt() != null && !b.getCreatedAt().isBefore(todayStart))
                .mapToLong(b -> b.getTotalAmount() == null ? 0L : b.getTotalAmount()).sum();
        long inTransit = all.stream()
                .filter(b -> "PENDING".equals(b.getStatus()) || "CONFIRMED".equals(b.getStatus()))
                .mapToLong(b -> b.getTotalAmount() == null ? 0L : b.getTotalAmount()).sum();
        List<ReconciliationDiff> diffs = diffMapper.selectList(null);
        long handled = diffs.stream().filter(d -> "HANDLED".equals(d.getHandleStatus())).count();
        long pending = diffs.stream().filter(d -> "PENDING".equals(d.getHandleStatus())).count();
        double rate = diffs.isEmpty() ? 0.0 : (double) handled / diffs.size();
        return new OverviewVo(todaySettled, inTransit, rate, pending);
    }

    // ==================== 内部工具 ====================

    private BatchVo toBatchVo(SettlementBatch b, Map<String, String> subjects, Map<String, Integer> counts, Map<String, String> arrived) {
        int days = b.getPeriodStart() != null && b.getPeriodEnd() != null
                ? (int) ChronoUnit.DAYS.between(b.getPeriodStart(), b.getPeriodEnd()) + 1 : 1;
        String cycle = days >= 20 ? "月结" : days >= 6 ? "周结" : "T+1";
        String label = "PAID".equals(b.getStatus()) ? "已到账" : "在途结算";
        return new BatchVo(b.getId(), b.getBatchNo(), subjects.getOrDefault(b.getId(), "—"), cycle,
                counts.getOrDefault(b.getId(), 0), b.getTotalAmount(), b.getTotalFee(),
                b.getStatus(), label, arrived.get(b.getId()), TimeUtil.fmt(b.getCreatedAt()));
    }

    private ItemVo toItemVo(SettlementItem i, Map<String, String> accountNames, Map<String, String> storeNames) {
        return new ItemVo(i.getId(), i.getBatchId(), i.getAccountId(), i.getStoreId(),
                accountNames.get(i.getAccountId()), storeNames.get(i.getStoreId()),
                i.getDueAmount(), i.getFeeAmount(), i.getSplitAmount(), i.getStatus(), TimeUtil.fmt(i.getCreatedAt()));
    }

    private ReconBatchVo toReconBatchVo(ReconciliationBatch b) {
        return new ReconBatchVo(b.getId(), b.getStatDate() == null ? null : b.getStatDate().toString(),
                b.getChannelId(), channelNames().get(b.getChannelId()), b.getPlatformAmount(),
                b.getChannelAmount(), b.getDiffCount(), b.getStatus(), TimeUtil.fmt(b.getCreatedAt()));
    }

    private DiffVo toDiffVo(ReconciliationDiff d, Map<String, String> channelNames) {
        long diff = (d.getPlatformAmount() == null ? 0 : d.getPlatformAmount())
                - (d.getChannelAmount() == null ? 0 : d.getChannelAmount());
        // 笔数：同批次同类型聚合条数（派生，不落库）
        long count = diffMapper.selectCount(new LambdaQueryWrapper<ReconciliationDiff>()
                .eq(ReconciliationDiff::getBatchId, d.getBatchId() == null ? "" : d.getBatchId())
                .eq(ReconciliationDiff::getDiffType, d.getDiffType()));
        return new DiffVo(d.getId(), d.getBatchId(), null, null,
                d.getOrderNo(), d.getDiffType(), DIFF_LABEL.getOrDefault(d.getDiffType(), d.getDiffType()),
                d.getPlatformAmount(), d.getChannelAmount(), diff, d.getHandleStatus(), d.getHandledBy(),
                d.getRemark(), (int) count, TimeUtil.fmt(d.getCreatedAt()));
    }

    private ExportTaskVo toExportVo(ExportTask t) {
        return new ExportTaskVo(t.taskId, t.type, t.status, t.downloadUrl, TimeUtil.fmt(t.createdAt));
    }

    /** 到账时间派生：从 audit_log 的 SETTLEMENT_CONFIRM 成功事件取 created_at。 */
    private Map<String, String> arrivedTimes() {
        return auditMapper.selectList(new LambdaQueryWrapper<AuditLog>()
                        .eq(AuditLog::getAction, "SETTLEMENT_CONFIRM")
                        .eq(AuditLog::getResult, "SUCCESS"))
                .stream().collect(Collectors.toMap(AuditLog::getTargetId,
                        a -> TimeUtil.fmt(a.getCreatedAt()), (a, b) -> a));
    }

    /** 结算主体派生：从批次号后缀映射字典主体名。 */
    private Map<String, String> subjectByBatch() {
        return batchMapper.selectList(null).stream()
                .collect(Collectors.toMap(SettlementBatch::getId,
                        b -> {
                            String suffix = b.getBatchNo() == null ? "" : b.getBatchNo();
                            return SUBJECT_RULES.stream()
                                    .filter(s -> suffix.endsWith(s.subjectType()))
                                    .map(SubjectRuleVo::subjectName).findFirst().orElse("连锁门店");
                        }, (a, b) -> a));
    }

    private Map<String, Integer> itemCounts() {
        return itemMapper.selectList(null).stream()
                .collect(Collectors.groupingBy(SettlementItem::getBatchId, Collectors.summingInt(x -> 1)));
    }

    private Map<String, String> accountNames() {
        return accountMapper.selectList(null).stream()
                .collect(Collectors.toMap(Account::getId, Account::getName, (a, b) -> a));
    }

    private Map<String, String> storeNames() {
        return storeMapper.selectList(null).stream()
                .collect(Collectors.toMap(Store::getId, Store::getName, (a, b) -> a));
    }

    /** 渠道名：渠道中心（03）在独立分支未合并，当前分支无 ChannelMapper；展示层用 channelId，名称留空。 */
    private Map<String, String> channelNames() {
        return Map.of();
    }

    /** cycle 筛选：派生字段无法 SQL 过滤，取出后按 period 跨度在内存过滤。 */
    private List<SettlementBatch> ruleFiltered(LambdaQueryWrapper<SettlementBatch> w, String cycle) {
        List<SettlementBatch> all = batchMapper.selectList(w);
        if (!notBlank(cycle)) return all;
        String c = cycle.trim();
        return all.stream().filter(b -> {
            int days = b.getPeriodStart() != null && b.getPeriodEnd() != null
                    ? (int) ChronoUnit.DAYS.between(b.getPeriodStart(), b.getPeriodEnd()) + 1 : 1;
            String derived = days >= 20 ? "MONTHLY" : days >= 6 ? "WEEKLY" : "T1";
            return derived.equalsIgnoreCase(c) || c.contains(derived) || derived.contains(c);
        }).toList();
    }

    private SettlementBatch requireBatch(String id) {
        if (id == null || id.isBlank()) throw new BizException(ErrorCode.BAD_REQUEST, "批次ID不能为空");
        SettlementBatch b = batchMapper.selectById(id);
        if (b == null) throw new BizException(ErrorCode.NOT_FOUND, "结算批次不存在");
        return b;
    }

    private static final class ExportTask {
        final String taskId; final String type; volatile String status; volatile String downloadUrl;
        final LocalDateTime createdAt; final ExportReq req;
        ExportTask(String taskId, String type, String status, String downloadUrl, LocalDateTime createdAt, ExportReq req) {
            this.taskId = taskId; this.type = type; this.status = status;
            this.downloadUrl = downloadUrl; this.createdAt = createdAt; this.req = req;
        }
    }

    private String currentUserId() {
        return AuthContext.get() == null ? "system" : AuthContext.get().getId();
    }
    private static boolean notBlank(String s) { return s != null && !s.isBlank(); }
    private LocalDate parseDate(String s) {
        try { return LocalDate.parse(s.trim().substring(0, 10)); }
        catch (Exception e) { throw new BizException(ErrorCode.BAD_REQUEST, "日期须为 yyyy-MM-dd"); }
    }
    private LocalTime parseTime(String s) {
        if (!notBlank(s)) return null;
        String v = s.trim();
        try {
            // 兼容 HH:mm 与 HH:mm:ss（前端回显后再保存时可能为 HH:mm）
            return v.length() == 5 ? LocalTime.parse(v + ":00") : LocalTime.parse(v.substring(0, 8));
        } catch (Exception e) { throw new BizException(ErrorCode.BAD_REQUEST, "时间须为 HH:mm 或 HH:mm:ss"); }
    }
    private static <T> List<T> page(List<T> all, Integer page, Integer pageSize) {
        long p = page == null || page < 1 ? 1 : page;
        long size = pageSize == null || pageSize < 1 ? 20 : Math.min(pageSize, 200);
        int from = (int) Math.min((p - 1) * size, all.size());
        int to = (int) Math.min(from + size, all.size());
        return all.subList(from, to);
    }
    private String newId(String prefix) {
        return prefix + "-" + System.currentTimeMillis() + "-" + UUID.randomUUID().toString().substring(0, 4);
    }
}
