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
    private final SplitRecordMapper splitRecordMapper;
    private final SysTenantMapper tenantMapper;
    private final StoreOrderMapper storeOrderMapper;
    private final RefundMapper refundMapper;
    private final ChannelMapper channelMapper;

    /** 导出任务内存态（演示可接受，重启失效）。 */
    private final Map<String, ExportTask> exportTasks = new ConcurrentHashMap<>();

    public AdminSettlementService(SettlementRuleMapper ruleMapper, SettlementBatchMapper batchMapper,
                                  SettlementItemMapper itemMapper, ReconciliationBatchMapper reconBatchMapper,
                                  ReconciliationDiffMapper diffMapper, AuditLogMapper auditMapper,
                                  AuditService auditService, AccountMapper accountMapper, StoreMapper storeMapper,
                                  SplitRecordMapper splitRecordMapper, SysTenantMapper tenantMapper,
                                  StoreOrderMapper storeOrderMapper, RefundMapper refundMapper,
                                  ChannelMapper channelMapper) {
        this.ruleMapper = ruleMapper;
        this.batchMapper = batchMapper;
        this.itemMapper = itemMapper;
        this.reconBatchMapper = reconBatchMapper;
        this.diffMapper = diffMapper;
        this.auditMapper = auditMapper;
        this.auditService = auditService;
        this.accountMapper = accountMapper;
        this.storeMapper = storeMapper;
        this.splitRecordMapper = splitRecordMapper;
        this.tenantMapper = tenantMapper;
        this.storeOrderMapper = storeOrderMapper;
        this.refundMapper = refundMapper;
        this.channelMapper = channelMapper;
    }

    // ==================== F6/F7/F8 结算规则 ====================

    /** 规则聚合：items 为可维护列表（按角色范围过滤），subjects/cycle 等兼容旧前端。 */
    public RuleVo rule() {
        List<SettlementRule> all = visibleRules();
        List<RuleItemVo> items = all.stream().map(this::toRuleItemVo).toList();
        SettlementRule first = all.stream().filter(r -> "CHAIN_STORE".equalsIgnoreCase(r.getSubjectType())).findFirst()
                .orElse(all.isEmpty() ? null : all.get(0));
        return new RuleVo(
                first == null ? null : first.getId(),
                first == null ? "T1" : first.getCycle(),
                first == null || first.getCutoffTime() == null ? "09:00:00" : first.getCutoffTime().format(DateTimeFormatter.ofPattern("HH:mm:ss")),
                first == null ? 0L : first.getMinAmount(),
                first == null ? 1 : first.getStatus(),
                SUBJECT_RULES, items);
    }

    /** 数据范围：超管/财务总监/财务专员看全部；商户管理员仅看 CHAIN_STORE/SUB_MERCHANT（自己所属主体，演示口径）。 */
    private List<SettlementRule> visibleRules() {
        List<SettlementRule> all = ruleMapper.selectList(
                new LambdaQueryWrapper<SettlementRule>().orderByAsc(SettlementRule::getSubjectType));
        if (isMerchantAdmin()) {
            return all.stream().filter(r -> "CHAIN_STORE".equalsIgnoreCase(r.getSubjectType())
                    || "SUB_MERCHANT".equalsIgnoreCase(r.getSubjectType())).toList();
        }
        return all;
    }

    private boolean isMerchantAdmin() {
        if (AuthContext.get() == null || AuthContext.get().getRoleCodes() == null) return false;
        return AuthContext.get().getRoleCodes().stream()
                .anyMatch(rc -> "PLATFORM_MERCHANT_ADMIN".equalsIgnoreCase(rc));
    }

    private RuleItemVo toRuleItemVo(SettlementRule r) {
        String subjectName = SUBJECT_RULES.stream()
                .filter(s -> s.subjectType().equalsIgnoreCase(r.getSubjectType() == null ? "" : r.getSubjectType()))
                .map(SubjectRuleVo::subjectName).findFirst().orElse(r.getSubjectType());
        return new RuleItemVo(r.getId(), r.getName(), r.getSubjectType(), subjectName,
                r.getScopeType(), r.getScopeId(), r.getCycle(),
                r.getCutoffTime() == null ? null : r.getCutoffTime().format(DateTimeFormatter.ofPattern("HH:mm:ss")),
                r.getTriggerMode(), r.getTriggerExpr(), r.getMinAmount(), r.getStatus(),
                r.getUpdatedAt() == null ? null : TimeUtil.fmt(r.getUpdatedAt()), r.getUpdatedBy(),
                true); // canEdit 由前端 can() 再判，这里仅表示记录可编辑（非系统锁）
    }

    /** 兼容旧前端：编辑默认（连锁门店）规则的四字段。 */
    @Transactional
    public RuleVo editRule(RuleEditReq req) {
        if (req.cycle() == null || !List.of("T0", "T1", "WEEKLY", "MONTHLY").contains(req.cycle().trim().toUpperCase()))
            throw new BizException(ErrorCode.BAD_REQUEST, "周期须为 T0/T1/WEEKLY/MONTHLY");
        if (req.minAmount() != null && req.minAmount() < 0) throw new BizException(ErrorCode.BAD_REQUEST, "最低结算金额非负（分）");
        SettlementRule r = ruleMapper.selectList(new LambdaQueryWrapper<SettlementRule>()
                        .eq(SettlementRule::getSubjectType, "CHAIN_STORE")).stream().findFirst().orElse(null);
        if (r == null) { r = new SettlementRule(); r.setId(newId("SR")); r.setTenantId("T001");
            r.setSubjectType("CHAIN_STORE"); r.setScopeType("ALL"); r.setName("连锁门店 · 标准结算");
            r.setTriggerMode("AUTO"); r.setCreatedAt(LocalDateTime.now()); ruleMapper.insert(r); }
        r.setCycle(req.cycle().trim().toUpperCase());
        r.setCutoffTime(parseTime(req.cutoffTime()));
        r.setMinAmount(req.minAmount() == null ? 0L : req.minAmount());
        r.setStatus(req.status() == null ? 1 : req.status());
        r.setUpdatedAt(LocalDateTime.now()); r.setUpdatedBy(currentUserId());
        ruleMapper.updateById(r);
        auditService.record("SETTLEMENT_RULE_EDIT", "settlement_rule", r.getId(),
                Map.of("cycle", r.getCycle(), "minAmount", r.getMinAmount(), "subjectType", r.getSubjectType()));
        return rule();
    }

    /** 新建/编辑规则（任务卡 §14）。 */
    @Transactional
    public RuleItemVo saveRule(RuleSaveReq req) {
        validateRuleSave(req);
        if (isMerchantAdmin() && !isOwnSubject(req.subjectType()))
            throw new BizException(ErrorCode.OUT_OF_SCOPE, "商户管理员仅可配置自己所属主体的规则");
        SettlementRule r = (req.id() == null || req.id().isBlank()) ? new SettlementRule() : ruleMapper.selectById(req.id());
        boolean isNew = r == null || r.getId() == null;
        if (isNew) {
            // 唯一键预检：同租户+主体+范围已存在则友好拒绝（避免 DuplicateKeyException→50000）
            String scopeType = req.scopeType() == null ? "ALL" : req.scopeType().trim().toUpperCase();
            String scopeId = "ALL".equals(scopeType) ? null : req.scopeId();
            LambdaQueryWrapper<SettlementRule> dupQuery = new LambdaQueryWrapper<SettlementRule>()
                    .eq(SettlementRule::getSubjectType, req.subjectType().trim().toUpperCase())
                    .eq(SettlementRule::getScopeType, scopeType);
            // eq(col, null) 会生成 scope_id = NULL（永远为假），必须用 isNull 才能匹配 ALL 范围
            if (scopeId == null) dupQuery.isNull(SettlementRule::getScopeId);
            else dupQuery.eq(SettlementRule::getScopeId, scopeId);
            long dup = ruleMapper.selectCount(dupQuery);
            if (dup > 0) throw new BizException(ErrorCode.BAD_REQUEST, "该主体+适用范围的规则已存在，请编辑已有规则");
            r = new SettlementRule(); r.setId(newId("SR")); r.setTenantId("T001"); r.setCreatedAt(LocalDateTime.now());
        }
        applyRuleSave(r, req);
        r.setUpdatedAt(LocalDateTime.now()); r.setUpdatedBy(currentUserId());
        if (isNew) ruleMapper.insert(r); else ruleMapper.updateById(r);
        auditService.record(isNew ? "SETTLEMENT_RULE_CREATE" : "SETTLEMENT_RULE_EDIT", "settlement_rule", r.getId(),
                Map.of("name", r.getName(), "subjectType", r.getSubjectType(), "cycle", r.getCycle(),
                        "triggerMode", r.getTriggerMode(), "status", r.getStatus()));
        return toRuleItemVo(r);
    }

    /** 按规则ID手动触发批次（用规则自身主体，任务卡 F8）。 */
    @Transactional
    public BatchVo triggerRuleById(String id) {
        SettlementRule r = id == null ? null : ruleMapper.selectById(id);
        if (r == null) throw new BizException(ErrorCode.NOT_FOUND, "规则不存在");
        String subjectType = r.getSubjectType() == null ? "CORPORATE" : r.getSubjectType();
        return generateBatch(new BatchCreateReq(subjectType, null, null, null));
    }

    /** 启停规则。 */
    @Transactional
    public RuleItemVo toggleRule(RuleToggleReq req) {
        if (req == null || !notBlank(req.id())) throw new BizException(ErrorCode.BAD_REQUEST, "规则ID不能为空");
        SettlementRule r = ruleMapper.selectById(req.id());
        if (r == null) throw new BizException(ErrorCode.NOT_FOUND, "规则不存在");
        if (isMerchantAdmin() && !isOwnSubject(r.getSubjectType()))
            throw new BizException(ErrorCode.OUT_OF_SCOPE, "商户管理员仅可配置自己所属主体的规则");
        int st = req.status() == null ? (r.getStatus() == null || r.getStatus() == 0 ? 1 : 0) : req.status();
        r.setStatus(st); r.setUpdatedAt(LocalDateTime.now()); r.setUpdatedBy(currentUserId());
        ruleMapper.updateById(r);
        auditService.record("SETTLEMENT_RULE_TOGGLE", "settlement_rule", r.getId(),
                Map.of("status", st, "subjectType", r.getSubjectType()));
        return toRuleItemVo(r);
    }

    /** 删除规则（物理删除，演示可接受）。 */
    @Transactional
    public void deleteRule(String id) {
        if (!notBlank(id)) throw new BizException(ErrorCode.BAD_REQUEST, "规则ID不能为空");
        SettlementRule r = ruleMapper.selectById(id);
        if (r == null) throw new BizException(ErrorCode.NOT_FOUND, "规则不存在");
        if (isMerchantAdmin() && !isOwnSubject(r.getSubjectType()))
            throw new BizException(ErrorCode.OUT_OF_SCOPE, "商户管理员仅可配置自己所属主体的规则");
        ruleMapper.deleteById(id);
        auditService.record("SETTLEMENT_RULE_DELETE", "settlement_rule", id,
                Map.of("subjectType", r.getSubjectType(), "name", r.getName()));
    }

    private boolean isOwnSubject(String subjectType) {
        return "CHAIN_STORE".equalsIgnoreCase(subjectType) || "SUB_MERCHANT".equalsIgnoreCase(subjectType);
    }

    private void validateRuleSave(RuleSaveReq req) {
        if (req == null) throw new BizException(ErrorCode.BAD_REQUEST, "请求不能为空");
        if (!notBlank(req.name())) throw new BizException(ErrorCode.BAD_REQUEST, "规则名称不能为空");
        if (!notBlank(req.subjectType()) || SUBJECT_RULES.stream().noneMatch(s -> s.subjectType().equalsIgnoreCase(req.subjectType())))
            throw new BizException(ErrorCode.BAD_REQUEST, "主体类型须为 CHAIN_STORE/SUB_MERCHANT/HQ/CORPORATE");
        if (req.cycle() == null || !List.of("T0", "T1", "WEEKLY", "MONTHLY").contains(req.cycle().trim().toUpperCase()))
            throw new BizException(ErrorCode.BAD_REQUEST, "周期须为 T0/T1/WEEKLY/MONTHLY");
        if (req.minAmount() != null && req.minAmount() < 0) throw new BizException(ErrorCode.BAD_REQUEST, "最低结算金额非负（分）");
        if (req.scopeType() != null && !List.of("ALL", "STORE", "SUB_MERCHANT").contains(req.scopeType().trim().toUpperCase()))
            throw new BizException(ErrorCode.BAD_REQUEST, "适用对象须为 ALL/STORE/SUB_MERCHANT");
        if (req.triggerMode() != null && !List.of("AUTO", "MANUAL").contains(req.triggerMode().trim().toUpperCase()))
            throw new BizException(ErrorCode.BAD_REQUEST, "触发方式须为 AUTO/MANUAL");
    }

    private void applyRuleSave(SettlementRule r, RuleSaveReq req) {
        r.setName(req.name().trim());
        r.setSubjectType(req.subjectType().trim().toUpperCase());
        r.setScopeType(req.scopeType() == null ? "ALL" : req.scopeType().trim().toUpperCase());
        r.setScopeId(r.getScopeType().equals("ALL") ? null : req.scopeId());
        r.setCycle(req.cycle().trim().toUpperCase());
        r.setCutoffTime(parseTime(req.cutoffTime()));
        r.setTriggerMode(req.triggerMode() == null ? "AUTO" : req.triggerMode().trim().toUpperCase());
        r.setTriggerExpr(req.triggerExpr());
        r.setMinAmount(req.minAmount() == null ? 0L : req.minAmount());
        r.setStatus(req.status() == null ? 1 : req.status());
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
        String subjectType = req.subjectType().trim().toUpperCase();
        // 规则从库读取（任务卡 §14：真正生效）；无库规则时回退字典默认（兼容）
        SettlementRule rule = ruleMapper.selectList(new LambdaQueryWrapper<SettlementRule>()
                        .eq(SettlementRule::getSubjectType, subjectType)
                        .eq(SettlementRule::getStatus, 1)).stream().findFirst().orElse(null);
        SubjectRuleVo subject = SUBJECT_RULES.stream()
                .filter(s -> s.subjectType().equalsIgnoreCase(subjectType))
                .findFirst().orElseThrow(() -> new BizException(ErrorCode.BAD_REQUEST, "未知结算主体类型"));
        if (rule != null && "MANUAL".equalsIgnoreCase(rule.getTriggerMode()))
            throw new BizException(ErrorCode.BAD_REQUEST, "该主体规则为手动触发，请通过手动触发入口生成");
        LocalDate end = req.periodEnd() == null ? LocalDate.now() : parseDate(req.periodEnd());
        LocalDate start = req.periodStart() == null ? end.minusDays(1) : parseDate(req.periodStart());
        String batchNo = "SET-" + end.format(DateTimeFormatter.ofPattern("yyyyMMdd")) + "-" + subjectType;
        // 幂等：同 period + 主体不重复生成（业务层先查后写 + 唯一键兜底）
        List<SettlementBatch> exists = batchMapper.selectList(new LambdaQueryWrapper<SettlementBatch>()
                .eq(SettlementBatch::getBatchNo, batchNo));
        if (!exists.isEmpty()) return toBatchVo(exists.get(0), subjectByBatch(), itemCounts(), arrivedTimes());

        // 按期间 SUCCESS 分账记录汇总该主体的真实应结明细，无应结数据不生成 0 元空壳批次
        // 取 SUCCESS 与 REVERSED 净额，避免已退款冲销的订单被重复计入应结
        List<SplitRecord> periodSplits = splitRecordMapper.selectList(new LambdaQueryWrapper<SplitRecord>()
                .in(SplitRecord::getStatus, "SUCCESS", "REVERSED")
                .ge(SplitRecord::getCreatedAt, start.atStartOfDay())
                .le(SplitRecord::getCreatedAt, end.plusDays(1).atStartOfDay()));
        Map<String, Account> accountById = accountMapper.selectList(null).stream()
                .collect(Collectors.toMap(Account::getId, a -> a, (a, b) -> a));
        String expectedType = switch (subjectType) {
            case "CHAIN_STORE" -> "STORE_SUB";
            case "SUB_MERCHANT" -> "SUB_MERCHANT";
            case "HQ" -> "PROFIT";
            case "CORPORATE" -> "PLATFORM_FEE";
            default -> "";
        };
        Map<String, Long> dueByAccount = new LinkedHashMap<>();
        Map<String, String> storeByAccount = new LinkedHashMap<>();
        for (SplitRecord sr : periodSplits) {
            Account acc = accountById.get(sr.getReceiverAccountId());
            if (acc == null || !expectedType.equals(acc.getType())) continue;
            long signed = sr.getAmount() == null ? 0L : sr.getAmount();
            if ("REVERSED".equals(sr.getStatus())) signed = -Math.abs(signed);
            dueByAccount.merge(acc.getId(), signed, Long::sum);
            storeByAccount.putIfAbsent(acc.getId(), acc.getOwnerId());
        }
        long due = dueByAccount.values().stream().mapToLong(Long::longValue).sum();
        if (rule != null && rule.getMinAmount() != null && rule.getMinAmount() > 0 && due < rule.getMinAmount()) {
            auditService.record("SETTLEMENT_THRESHOLD_DEFER", "settlement_rule", rule.getId(),
                    Map.of("subjectType", subjectType, "due", due, "minAmount", rule.getMinAmount(),
                            "note", "应结未达门槛，顺延下一期"));
            throw new BizException(ErrorCode.BAD_REQUEST,
                    "应结金额 " + due + " 分未达门槛 " + rule.getMinAmount() + " 分，顺延下一期");
        }
        if (due <= 0) {
            auditService.record("SETTLEMENT_EMPTY_SKIP", "settlement_rule",
                    rule == null ? subjectType : rule.getId(),
                    Map.of("subjectType", subjectType, "periodStart", start.toString(), "periodEnd", end.toString()));
            throw new BizException(ErrorCode.BAD_REQUEST, "该期间无应结分账数据，未生成空批次");
        }
        long fee = storeOrderMapper.selectList(new LambdaQueryWrapper<StoreOrder>()
                        .ge(StoreOrder::getCreatedAt, start.atStartOfDay())
                        .le(StoreOrder::getCreatedAt, end.plusDays(1).atStartOfDay()))
                .stream().mapToLong(o -> o.getFeeAmount() == null ? 0L : o.getFeeAmount()).sum();

        SettlementBatch b = new SettlementBatch();
        b.setId(newId("SB"));
        b.setBatchNo(batchNo);
        b.setPeriodStart(start);
        b.setPeriodEnd(end);
        b.setStatus("PENDING");
        b.setTotalAmount(due);
        b.setTotalFee(fee);
        b.setCreatedAt(LocalDateTime.now());
        batchMapper.insert(b);
        for (Map.Entry<String, Long> entry : dueByAccount.entrySet()) {
            SettlementItem item = new SettlementItem();
            item.setId(newId("SI"));
            item.setBatchId(b.getId());
            item.setAccountId(entry.getKey());
            item.setStoreId(storeByAccount.get(entry.getKey()));
            item.setDueAmount(entry.getValue());
            item.setFeeAmount(0L);
            item.setSplitAmount(entry.getValue());
            item.setStatus("PENDING");
            item.setCreatedAt(LocalDateTime.now());
            itemMapper.insert(item);
        }
        // 规则快照写审计：历史批次不回改（规则修改不影响已生成批次）
        auditService.record("SETTLEMENT_BATCH_CREATE", "settlement_batch", b.getId(),
                Map.of("batchNo", batchNo, "subject", subject.subjectName(),
                        "ruleId", rule == null ? "" : rule.getId(),
                        "ruleCycle", rule == null ? subject.cycle() : rule.getCycle(),
                        "ruleSnapshot", rule == null ? "字典默认" : rule.getName() + "/" + rule.getCycle()
                                + "/" + rule.getTriggerMode() + "/min=" + rule.getMinAmount()));
        return toBatchVo(b, subjectByBatch(), itemCounts(), arrivedTimes());
    }

    /** 该主体在期间的应结金额（演示口径：期间内 SUCCESS 分账记录总额；真实系统应查订单/账单）。 */
    private long dueAmountForSubject(String subjectType, LocalDate start, LocalDate end) {
        // SplitRecord 表由 04 模块提供，当前分支继承自 04，可安全引用
        return splitRecordMapper.selectList(new LambdaQueryWrapper<com.qinghe.paycloud.entity.SplitRecord>()
                        .eq(com.qinghe.paycloud.entity.SplitRecord::getStatus, "SUCCESS")
                        .ge(com.qinghe.paycloud.entity.SplitRecord::getCreatedAt, start.atStartOfDay())
                        .le(com.qinghe.paycloud.entity.SplitRecord::getCreatedAt, end.plusDays(1).atStartOfDay()))
                .stream().mapToLong(sr -> sr.getAmount() == null ? 0L : sr.getAmount()).sum();
    }

    /** 定时批次：按规则 cycle + cutoff_time 触发；T1 每日 09:00 / T0 每日 22:30（演示：每 5 分钟扫描一次，同 period 幂等）。
     *  定时任务无登录上下文，必须逐租户注入上下文，否则 TenantLineInnerInterceptor 会把 tenant_id 写成空串，
     *  批次落到空租户、后台看不到，也会绕过 (tenant_id,batch_no) 唯一键产生重复批次。 */
    @Scheduled(fixedDelayString = "${settlement.batch-interval-ms:300000}")
    public void scheduledBatch() {
        Set<String> tenantIds = new LinkedHashSet<>();
        try {
            tenantMapper.selectList(new LambdaQueryWrapper<SysTenant>().eq(SysTenant::getStatus, 1))
                    .forEach(t -> tenantIds.add(t.getId()));
        } catch (Exception ignored) { /* 兼容 sys_tenant 未初始化 */ }
        accountMapper.selectList(null).stream()
                .map(Account::getTenantId).filter(id -> id != null && !id.isBlank()).forEach(tenantIds::add);
        LocalDate yesterday = LocalDate.now().minusDays(1);
        for (String tenantId : tenantIds) {
            runAsSystemTenant(tenantId, () -> {
                try {
                    generateBatch(new BatchCreateReq("CHAIN_STORE", yesterday.toString(), yesterday.toString(), null));
                    generateBatch(new BatchCreateReq("SUB_MERCHANT", yesterday.toString(), yesterday.toString(), null));
                } catch (Exception ignored) { /* 单租户失败不影响其他租户；下一轮幂等重试 */ }
            });
        }
    }

    /** 系统任务上下文：只补 tenant_id，不赋予任何登录权限，任务结束即清理，避免污染线程池。 */
    private void runAsSystemTenant(String tenantId, Runnable task) {
        StoreStaff system = new StoreStaff();
        system.setId("SYSTEM");
        system.setTenantId(tenantId);
        system.setPortal("ADMIN");
        system.setStatus(1);
        AuthContext.set(system);
        try {
            task.run();
        } finally {
            AuthContext.clear();
        }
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
    /** 对账差异演示口径（无真实渠道账单，接口审计与前端均明确标注）：
     *  平台账 = 对账日支付订单（SUCCESS/PARTIAL_REFUNDED/REFUNDED）实付 − 已退款（DONE/SUCCESS）的净额合计；
     *  已全额退款（净额 0）订单不计入模拟差异；按 channelId 过滤时仅取该渠道订单，空为全渠道；
     *  渠道账按净额模拟 LONG(渠道长款)/SHORT(平台短款)/FEE(手续费差异)，每批最多前 3 笔，其余账平；
     *  同 stat_date + channel_id 幂等；同日全渠道与按渠道批次互斥，避免同订单跨批次重复差异。 */
    public ReconBatchVo reconcile(ReconcileReq req) {
        if (req == null || !notBlank(req.statDate())) throw new BizException(ErrorCode.BAD_REQUEST, "stat_date 不能为空");
        LocalDate statDate = parseDate(req.statDate());
        String channelId = notBlank(req.channelId()) ? req.channelId().trim() : null;
        Map<String, String> channels = channelNames();
        if (channelId != null && !channels.containsKey(channelId)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "渠道不存在：" + channelId);
        }
        // channelId 可为空（全渠道），eq(col,null) 生成 = NULL 永远为假，须用 isNull 才能保证幂等
        LambdaQueryWrapper<ReconciliationBatch> existQuery = new LambdaQueryWrapper<ReconciliationBatch>()
                .eq(ReconciliationBatch::getStatDate, statDate);
        if (channelId == null) existQuery.isNull(ReconciliationBatch::getChannelId);
        else existQuery.eq(ReconciliationBatch::getChannelId, channelId);
        List<ReconciliationBatch> exists = reconBatchMapper.selectList(existQuery);
        if (!exists.isEmpty()) return toReconBatchVo(exists.get(0));

        // 互斥保护：同一天不允许全渠道批次与按渠道批次并存，杜绝同一订单在不同批次重复生成差异
        LambdaQueryWrapper<ReconciliationBatch> conflict = new LambdaQueryWrapper<ReconciliationBatch>()
                .eq(ReconciliationBatch::getStatDate, statDate);
        if (channelId == null) conflict.isNotNull(ReconciliationBatch::getChannelId);
        else conflict.isNull(ReconciliationBatch::getChannelId);
        Long conflictCount = reconBatchMapper.selectCount(conflict);
        if (conflictCount != null && conflictCount > 0) {
            throw new BizException(ErrorCode.BAD_REQUEST, channelId == null
                    ? "该日期已存在按渠道对账批次，不能重复生成全渠道批次"
                    : "该日期已存在全渠道对账批次，请勿重复生成按渠道对账批次");
        }

        // 平台账：对账日支付订单（可按渠道过滤），金额按实付减退款净额
        LambdaQueryWrapper<StoreOrder> orderQuery = new LambdaQueryWrapper<StoreOrder>()
                .ge(StoreOrder::getCreatedAt, statDate.atStartOfDay())
                .le(StoreOrder::getCreatedAt, statDate.atTime(23, 59, 59))
                .in(StoreOrder::getStatus, "SUCCESS", "PARTIAL_REFUNDED", "REFUNDED")
                .orderByDesc(StoreOrder::getCreatedAt)
                .orderByDesc(StoreOrder::getId);
        if (channelId != null) orderQuery.eq(StoreOrder::getChannelId, channelId);
        List<StoreOrder> dayOrders = storeOrderMapper.selectList(orderQuery);

        Map<String, Long> refundByOrder = new HashMap<>();
        if (!dayOrders.isEmpty()) {
            List<String> ids = dayOrders.stream().map(StoreOrder::getId).toList();
            for (Refund r : refundMapper.selectList(new LambdaQueryWrapper<Refund>()
                    .in(Refund::getOrderId, ids)
                    .in(Refund::getStatus, "DONE", "SUCCESS"))) {
                refundByOrder.merge(r.getOrderId(), r.getAmount() == null ? 0L : r.getAmount(), Long::sum);
            }
        }
        List<StoreOrder> compared = new ArrayList<>();
        Map<String, Long> netByOrder = new HashMap<>();
        for (StoreOrder o : dayOrders) {
            long paid = o.getAmount() == null ? 0L : o.getAmount();
            long refunded = Math.max(0L, refundByOrder.getOrDefault(o.getId(), 0L));
            if ("REFUNDED".equals(o.getStatus()) && refunded < paid) refunded = paid; // 历史全额退款单兜底
            long net = paid - refunded;
            if (net <= 0) continue; // 已全额退款净额 0，不计入差异模拟
            compared.add(o);
            netByOrder.put(o.getId(), net);
        }

        long platformAmount = 0L, channelAmount = 0L, diffCount = 0L;
        List<ReconciliationDiff> newDiffs = new ArrayList<>();
        String batchId = newId("RB");
        String[] types = {"LONG", "SHORT", "FEE"};
        for (int i = 0; i < compared.size(); i++) {
            StoreOrder o = compared.get(i);
            long platform = netByOrder.getOrDefault(o.getId(), 0L);
            long channel = platform;
            if (i < 3) {
                long delta = Math.max(100L, platform / 100); // 偏差至少 1 元、约 1%
                if (i == 0) channel = platform + delta;                                   // LONG 渠道长款
                else if (i == 1) channel = Math.max(0L, platform - delta);                 // SHORT 平台短款
                else channel = Math.max(0L, platform - Math.max(50L, platform / 200));     // FEE 手续费口径
                ReconciliationDiff d = new ReconciliationDiff();
                d.setId(newId("RD"));
                d.setBatchId(batchId);
                d.setOrderNo(o.getOrderNo());
                d.setDiffType(types[i]);
                d.setPlatformAmount(platform);
                d.setChannelAmount(channel);
                d.setHandleStatus("PENDING");
                d.setCreatedAt(LocalDateTime.now());
                newDiffs.add(d);
                diffCount++;
            }
            platformAmount += platform;
            channelAmount += channel;
        }

        ReconciliationBatch b = new ReconciliationBatch();
        b.setId(batchId);
        b.setStatDate(statDate);
        b.setChannelId(channelId);
        b.setPlatformAmount(platformAmount);
        b.setChannelAmount(channelAmount);
        b.setDiffCount((int) diffCount);
        b.setStatus(diffCount == 0 ? "COMPLETED" : "PENDING");
        b.setCreatedAt(LocalDateTime.now());
        reconBatchMapper.insert(b);
        for (ReconciliationDiff d : newDiffs) diffMapper.insert(d);
        auditService.record("RECONCILE_CREATE", "reconciliation_batch", b.getId(),
                Map.of("statDate", statDate.toString(), "channelId", channelId == null ? "ALL" : channelId,
                        "diffCount", diffCount, "platformAmount", platformAmount, "channelAmount", channelAmount,
                        "note", "演示口径：平台账取订单实付扣已退款净额，渠道账按净额模拟三类差异；全渠道与按渠道批次互斥"));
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
        // 批次状态闭环：全部差异 HANDLED → COMPLETED；仍有待处理/未核销 → PENDING
        String batchStatus = null;
        if (notBlank(d.getBatchId())) {
            Long remaining = diffMapper.selectCount(new LambdaQueryWrapper<ReconciliationDiff>()
                    .eq(ReconciliationDiff::getBatchId, d.getBatchId())
                    .ne(ReconciliationDiff::getHandleStatus, "HANDLED"));
            ReconciliationBatch batch = reconBatchMapper.selectById(d.getBatchId());
            if (batch != null) {
                String next = remaining == null || remaining == 0 ? "COMPLETED" : "PENDING";
                if (!next.equals(batch.getStatus())) {
                    batch.setStatus(next);
                    reconBatchMapper.updateById(batch);
                }
                batchStatus = next;
            }
        }
        auditService.record("RECONCILE_DIFF_HANDLE", "reconciliation_diff", d.getId(),
                Map.of("orderNo", d.getOrderNo() == null ? "" : d.getOrderNo(), "diffType", d.getDiffType(),
                        "remark", d.getRemark() == null ? "" : d.getRemark(),
                        "batchStatus", batchStatus == null ? "" : batchStatus));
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
        // channelId 可为空（对账不限定渠道），Map.of() 的 get(null) 会抛 NPE，须先判空
        String channelId = b.getChannelId();
        return new ReconBatchVo(b.getId(), b.getStatDate() == null ? null : b.getStatDate().toString(),
                channelId, channelId == null ? null : channelNames().get(channelId), b.getPlatformAmount(),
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

    /** 渠道名：从 channels 表读取（租户拦截器自动过滤），用于对账批次/差异展示与渠道校验。 */
    private Map<String, String> channelNames() {
        List<Channel> channels = channelMapper.selectList(new LambdaQueryWrapper<Channel>());
        Map<String, String> out = new HashMap<>();
        for (Channel c : channels) {
            if (c.getId() != null && c.getName() != null) out.put(c.getId(), c.getName());
        }
        return out;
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
