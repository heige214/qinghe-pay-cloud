package com.qinghe.paycloud.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qinghe.paycloud.auth.AuthContext;
import com.qinghe.paycloud.common.AuditService;
import com.qinghe.paycloud.common.BizException;
import com.qinghe.paycloud.common.ErrorCode;
import com.qinghe.paycloud.common.TimeUtil;
import com.qinghe.paycloud.common.TraceContext;
import com.qinghe.paycloud.dto.AdminAccountDtos.*;
import com.qinghe.paycloud.entity.*;
import com.qinghe.paycloud.mapper.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 04 账户与分账后台业务。
 * 全部新增逻辑，不改动门店端 OrderService / 02 交易中心 AdminOrderService。
 * 金额一律分；ratio 一律万分比（10000=100%）；租户由 TenantLineInnerInterceptor 注入。
 */
@Service
public class AdminAccountService {

    private static final int RATIO_TOTAL = 10000;
    private static final long RETRY_LIMIT_DEFAULT = 3L;
    private static final Logger log = LoggerFactory.getLogger(AdminAccountService.class);

    private final AccountMapper accountMapper;
    private final AccountLedgerMapper ledgerMapper;
    private final SplitRuleMapper ruleMapper;
    private final SplitRuleItemMapper itemMapper;
    private final SplitRecordMapper splitMapper;
    private final StoreOrderMapper orderMapper;
    private final RefundMapper refundMapper;
    private final AuditService auditService;
    private final SysTenantMapper tenantMapper;
    private final ObjectMapper objectMapper;
    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate txTemplate;

    @Value("${split.retry-limit:3}")
    private long retryLimit;

    public AdminAccountService(AccountMapper accountMapper, AccountLedgerMapper ledgerMapper,
                               SplitRuleMapper ruleMapper, SplitRuleItemMapper itemMapper,
                               SplitRecordMapper splitMapper, StoreOrderMapper orderMapper,
                               RefundMapper refundMapper,
                               AuditService auditService, SysTenantMapper tenantMapper, ObjectMapper objectMapper,
                               JdbcTemplate jdbcTemplate, TransactionTemplate txTemplate) {
        this.accountMapper = accountMapper;
        this.ledgerMapper = ledgerMapper;
        this.ruleMapper = ruleMapper;
        this.itemMapper = itemMapper;
        this.splitMapper = splitMapper;
        this.orderMapper = orderMapper;
        this.refundMapper = refundMapper;
        this.auditService = auditService;
        this.tenantMapper = tenantMapper;
        this.objectMapper = objectMapper;
        this.jdbcTemplate = jdbcTemplate;
        this.txTemplate = txTemplate;
    }

    // ==================== F1 规则列表 / 详情 ====================

    public List<RuleVo> listRules() {
        return ruleMapper.selectList(new LambdaQueryWrapper<SplitRule>().orderByDesc(SplitRule::getCreatedAt))
                .stream().map(r -> new RuleVo(r.getId(), r.getName(), r.getStatus(),
                        TimeUtil.fmt(r.getEffectiveAt()), "ACTIVE".equals(r.getStatus()),
                        itemMapper.selectCount(new LambdaQueryWrapper<SplitRuleItem>()
                                .eq(SplitRuleItem::getRuleId, r.getId())).intValue(),
                        dim(r.getBizType()), dim(r.getSubjectScope())))
                .toList();
    }

    public RuleDetailVo ruleDetail(String id) {
        SplitRule r = requireRule(id);
        Map<String, String> accountNames = accountNames();
        List<RuleItemVo> items = itemMapper.selectList(new LambdaQueryWrapper<SplitRuleItem>()
                        .eq(SplitRuleItem::getRuleId, id).orderByAsc(SplitRuleItem::getPriority))
                .stream()
                .map(it -> new RuleItemVo(it.getId(), it.getReceiverType(), String.valueOf(it.getRatio()),
                        it.getAccountId(), accountNames.get(it.getAccountId()), it.getPriority()))
                .toList();
        return new RuleDetailVo(r.getId(), r.getName(), r.getStatus(), TimeUtil.fmt(r.getEffectiveAt()),
                r.getCreatedBy(), TimeUtil.fmt(r.getCreatedAt()), items,
                dim(r.getBizType()), dim(r.getSubjectScope()));
    }

    // ==================== F2 新建 / 编辑规则 ====================

    @Transactional
    public RuleVo createRule(SplitRuleCreateReq req) {
        validateRule(req);
        String id = newId("SR");
        SplitRule r = new SplitRule();
        r.setId(id);
        r.setName(req.name().trim());
        r.setStatus(req.status() == null || req.status().isBlank() ? "DRAFT" : req.status().trim().toUpperCase());
        r.setEffectiveAt(parseDate(req.effectiveAt()));
        r.setBizType(normalizeBizType(req.bizType()));
        r.setSubjectScope(normalizeSubjectScope(req.subjectScope()));
        r.setCreatedBy(currentUserId());
        r.setCreatedAt(LocalDateTime.now());
        ruleMapper.insert(r);
        saveItems(id, req.receivers());
        audit("RULE_CREATE", "split_rule", id, Map.of("name", r.getName(), "items", req.receivers().size(),
                "bizType", r.getBizType(), "subjectScope", r.getSubjectScope()));
        return new RuleVo(id, r.getName(), r.getStatus(), TimeUtil.fmt(r.getEffectiveAt()),
                "ACTIVE".equals(r.getStatus()), req.receivers().size(), r.getBizType(), r.getSubjectScope());
    }

    @Transactional
    public RuleVo updateRule(String id, SplitRuleCreateReq req) {
        SplitRule r = requireRule(id);
        validateRule(req);
        r.setName(req.name().trim());
        if (req.status() != null && !req.status().isBlank()) r.setStatus(req.status().trim().toUpperCase());
        if (req.effectiveAt() != null) r.setEffectiveAt(parseDate(req.effectiveAt()));
        r.setBizType(normalizeBizType(req.bizType()));
        r.setSubjectScope(normalizeSubjectScope(req.subjectScope()));
        ruleMapper.updateById(r);
        itemMapper.delete(new LambdaQueryWrapper<SplitRuleItem>().eq(SplitRuleItem::getRuleId, id));
        saveItems(id, req.receivers());
        audit("RULE_UPDATE", "split_rule", id, Map.of("name", r.getName(), "items", req.receivers().size(),
                "bizType", r.getBizType(), "subjectScope", r.getSubjectScope()));
        return new RuleVo(id, r.getName(), r.getStatus(), TimeUtil.fmt(r.getEffectiveAt()),
                "ACTIVE".equals(r.getStatus()), req.receivers().size(), r.getBizType(), r.getSubjectScope());
    }

    // ==================== F3 试算（不落库）====================

    public PreviewVo preview(PreviewReq req) {
        if (req.amount() == null || req.amount() < 0) throw new BizException(ErrorCode.BAD_REQUEST, "金额必须为非负整数（分）");
        List<ReceiverReq> receivers = normalizeReceivers(req.receivers());
        List<PreviewDetailVo> details = new ArrayList<>();
        long allocated = 0;
        for (ReceiverReq rc : receivers) {
            long amt = Math.round(req.amount() * (double) rc.ratio() / RATIO_TOTAL);
            allocated += amt;
            details.add(new PreviewDetailVo(rc.receiverType(), rc.name(), rc.ratio(), amt));
        }
        return new PreviewVo(req.amount(), details, req.amount() - allocated);
    }

    // ==================== F4 启停 ====================

    @Transactional
    public RuleVo changeStatus(String id, StatusReq req) {
        SplitRule r = requireRule(id);
        if (req.status() == null || !List.of("DRAFT", "ACTIVE", "INACTIVE").contains(req.status().trim().toUpperCase()))
            throw new BizException(ErrorCode.BAD_REQUEST, "状态须为 DRAFT/ACTIVE/INACTIVE");
        r.setStatus(req.status().trim().toUpperCase());
        if (req.effectiveAt() != null) r.setEffectiveAt(parseDate(req.effectiveAt()));
        ruleMapper.updateById(r);
        audit("RULE_STATUS", "split_rule", id, Map.of("status", r.getStatus()));
        int count = itemMapper.selectCount(new LambdaQueryWrapper<SplitRuleItem>().eq(SplitRuleItem::getRuleId, id)).intValue();
        return new RuleVo(id, r.getName(), r.getStatus(), TimeUtil.fmt(r.getEffectiveAt()),
                "ACTIVE".equals(r.getStatus()), count, dim(r.getBizType()), dim(r.getSubjectScope()));
    }

    // ==================== F5/F6/F7 账户树 / 新增 / 流水 ====================

    public List<AccountNodeVo> accountTree() {
        List<Account> all = accountMapper.selectList(null);
        Map<String, List<Account>> byParent = all.stream()
                .collect(Collectors.groupingBy(a -> a.getParentId() == null ? "" : a.getParentId()));
        return buildTree("", byParent);
    }

    public PageVo<AccountVo> listAccounts(String type, String ownerId, Integer page, Integer pageSize) {
        LambdaQueryWrapper<Account> w = new LambdaQueryWrapper<>();
        if (type != null && !type.isBlank()) w.eq(Account::getType, type.trim().toUpperCase());
        if (ownerId != null && !ownerId.isBlank()) w.eq(Account::getOwnerId, ownerId.trim());
        w.orderByAsc(Account::getType).orderByAsc(Account::getId);
        List<Account> all = accountMapper.selectList(w);
        List<Account> rows = page(all, page, pageSize);
        return new PageVo<>(rows.stream().map(this::toAccountVo).toList(), all.size());
    }

    @Transactional
    public AccountVo createAccount(AccountCreateReq req) {
        if (req.name() == null || req.name().isBlank()) throw new BizException(ErrorCode.BAD_REQUEST, "账户名称不能为空");
        if (req.type() == null || !List.of("MAIN", "PROFIT", "PLATFORM_FEE", "STORE_SUB", "SUB_MERCHANT")
                .contains(req.type().trim().toUpperCase()))
            throw new BizException(ErrorCode.BAD_REQUEST, "账户类型须为 MAIN/PROFIT/PLATFORM_FEE/STORE_SUB/SUB_MERCHANT");
        if (req.parentId() != null && !req.parentId().isBlank() && accountMapper.selectById(req.parentId()) == null)
            throw new BizException(ErrorCode.NOT_FOUND, "上级账户不存在");
        String id = newId("AC");
        Account a = new Account();
        a.setId(id);
        a.setName(req.name().trim());
        a.setType(req.type().trim().toUpperCase());
        a.setParentId(req.parentId() == null || req.parentId().isBlank() ? null : req.parentId());
        a.setOwnerId(req.ownerId());
        a.setBalance(0L);
        a.setStatus("ACTIVE");
        a.setCreatedAt(LocalDateTime.now());
        accountMapper.insert(a);
        audit("ACCOUNT_CREATE", "account", id, Map.of("name", a.getName(), "type", a.getType()));
        return toAccountVo(a);
    }

    public PageVo<LedgerVo> accountLedger(String id, String bizType, Integer page, Integer pageSize) {
        if (accountMapper.selectById(id) == null) throw new BizException(ErrorCode.NOT_FOUND, "账户不存在");
        LambdaQueryWrapper<AccountLedger> w = new LambdaQueryWrapper<AccountLedger>()
                .eq(AccountLedger::getAccountId, id);
        if (bizType != null && !bizType.isBlank()) w.eq(AccountLedger::getBizType, bizType.trim().toUpperCase());
        w.orderByDesc(AccountLedger::getCreatedAt);
        List<AccountLedger> all = ledgerMapper.selectList(w);
        List<AccountLedger> rows = page(all, page, pageSize);
        return new PageVo<>(rows.stream().map(this::toLedgerVo).toList(), all.size());
    }

    // ==================== F8/F9 分账记录 / 按订单追溯 ====================

    public PageVo<RecordVo> listRecords(String orderId, String status, Integer page, Integer pageSize) {
        LambdaQueryWrapper<SplitRecord> w = new LambdaQueryWrapper<>();
        if (orderId != null && !orderId.isBlank()) w.eq(SplitRecord::getOrderId, orderId.trim());
        if (status != null && !status.isBlank()) w.eq(SplitRecord::getStatus, status.trim().toUpperCase());
        w.orderByDesc(SplitRecord::getCreatedAt);
        List<SplitRecord> all = splitMapper.selectList(w);
        List<SplitRecord> rows = page(all, page, pageSize);
        Map<String, String> names = accountNames();
        return new PageVo<>(rows.stream().map(r -> toRecordVo(r, names)).toList(), all.size());
    }

    // ==================== F10 分账执行（资金动作，幂等）====================

    /**
     * 分账执行（幂等 + 状态机）：先一次性落 PENDING 分账任务（唯一键兜底并发），
     * 再逐条在独立事务内入账；单条失败落 FAILED + fail_reason，允许部分成功、部分失败，
     * 由 autoRetry / 人工补偿继续处理，不再整段回滚导致「FAILED 永不产生」。
     */
    public List<RecordVo> execute(String orderId) {
        if (orderId == null || orderId.isBlank()) throw new BizException(ErrorCode.BAD_REQUEST, "订单ID不能为空");
        StoreOrder pre = orderMapper.selectById(orderId);
        if (pre == null) throw new BizException(ErrorCode.NOT_FOUND, "订单不存在: " + orderId);
        // 服务端强校验订单状态与净额：仅 SUCCESS/PARTIAL_REFUNDED 且未全额退款可分账，金额按实付-已退款计算
        long amount = splitBaseAmount(pre);
        List<SplitRecord> existing = splitMapper.selectList(
                new LambdaQueryWrapper<SplitRecord>().eq(SplitRecord::getOrderId, orderId));
        if (!existing.isEmpty()) return toVos(existing);
        // 按订单行加锁串行化并发触发（回调 + 查单补偿 + 手动 execute），account_ledger 唯一键再兜底
        StoreOrder locked = txTemplate.execute(s -> {
            StoreOrder o = orderMapper.selectForUpdate(orderId);
            if (o == null) throw new BizException(ErrorCode.NOT_FOUND, "订单不存在: " + orderId);
            return o;
        });
        if (locked == null) throw new BizException(ErrorCode.NOT_FOUND, "订单不存在: " + orderId);
        amount = splitBaseAmount(locked);
        String storeId = locked.getStoreId();
        if (storeId == null || storeId.isBlank()) {
            throw new BizException(ErrorCode.NOT_FOUND, "订单不存在或缺少门店归属: " + orderId);
        }
        final long splitAmount = amount;

        // F15：按订单业务类型（pay_method）与主体范围（tenant/store）匹配规则，精确维度优先于 ALL
        LocalDateTime now = LocalDateTime.now();
        List<SplitRule> candidates = ruleMapper.selectList(new LambdaQueryWrapper<SplitRule>()
                .eq(SplitRule::getStatus, "ACTIVE")
                .and(w -> w.isNull(SplitRule::getEffectiveAt).or().le(SplitRule::getEffectiveAt, now)))
                .stream()
                .filter(r -> ruleMatches(r, locked))
                .sorted(Comparator
                        .comparingInt((SplitRule r) -> ruleSpecificity(r, locked)).reversed()
                        .thenComparing(SplitRule::getEffectiveAt, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(SplitRule::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(SplitRule::getId, Comparator.reverseOrder()))
                .toList();
        if (candidates.isEmpty()) throw new BizException(ErrorCode.NOT_FOUND, "无匹配该订单业务类型/主体范围的有效分账规则");
        SplitRule rule = candidates.get(0);
        List<SplitRuleItem> items = itemMapper.selectList(new LambdaQueryWrapper<SplitRuleItem>()
                .eq(SplitRuleItem::getRuleId, rule.getId()).orderByAsc(SplitRuleItem::getPriority));
        if (items.isEmpty()) throw new BizException(ErrorCode.NOT_FOUND, "规则无明细项");

        String ruleSnapshot = toSnapshot(rule, items);
        long[] amounts = allocateAmounts(splitAmount, items);
        List<SplitRecord> pending;
        try {
            pending = txTemplate.execute(status -> {
                List<SplitRecord> recs = new ArrayList<>();
                for (int i = 0; i < items.size(); i++) {
                    SplitRuleItem item = items.get(i);
                    SplitRecord rec = buildRecord(orderId, rule.getId(), ruleSnapshot,
                            "", item.getRatio(), amounts[i], now);
                    // 账户停用/缺失属单条明细故障：落 FAILED 而非整批回滚，才能被 autoRetry / 人工补偿发现（F08）
                    try {
                        rec.setReceiverAccountId(resolveReceiverAccount(item, storeId));
                    } catch (Exception e) {
                        rec.setStatus("FAILED");
                        rec.setFailReason(brief(e.getMessage()));
                    }
                    recs.add(rec);
                }
                recs.forEach(splitMapper::insert);
                return recs;
            });
        } catch (org.springframework.dao.DuplicateKeyException e) {
            // 并发触发唯一键兜底：返回已存在的分账记录，绝不重复入账
            return toVos(splitMapper.selectList(new LambdaQueryWrapper<SplitRecord>()
                    .eq(SplitRecord::getOrderId, orderId)));
        }
        if (pending == null) return List.of();

        for (SplitRecord rec : pending) {
            if ("FAILED".equals(rec.getStatus())) {
                log.warn("分账明细账户解析失败 traceId={} recId={} orderId={} err={}",
                        TraceContext.current(), rec.getId(), orderId, rec.getFailReason());
                continue;
            }
            try {
                txTemplate.executeWithoutResult(s -> {
                    creditAccount(rec.getReceiverAccountId(), rec.getAmount(), "SPLIT", rec.getId());
                    rec.setStatus("SUCCESS");
                    rec.setFailReason(null);
                    splitMapper.updateById(rec);
                });
            } catch (Exception e) {
                rec.setStatus("FAILED");
                rec.setFailReason(brief(e.getMessage()));
                splitMapper.updateById(rec);
                log.warn("分账明细入账失败 traceId={} recId={} account={} err={}",
                        TraceContext.current(), rec.getId(), rec.getReceiverAccountId(), brief(e.getMessage()));
            }
        }
        List<SplitRecord> done = splitMapper.selectList(new LambdaQueryWrapper<SplitRecord>()
                .eq(SplitRecord::getOrderId, orderId).orderByAsc(SplitRecord::getId));
        long failed = done.stream().filter(r -> "FAILED".equals(r.getStatus())).count();
        audit("SPLIT_EXECUTE", "order", orderId,
                Map.of("amount", splitAmount, "records", done.size(), "failed", failed, "rule", rule.getId()));
        return toVos(done);
    }

    /** 兼容旧签名：分账金额一律按订单实付/已退款净额由服务端计算，入参 amount 忽略。 */
    public List<RecordVo> execute(String orderId, long ignoredAmount) {
        return execute(orderId);
    }

    /** 分账基数校验：仅 SUCCESS/PARTIAL_REFUNDED 且未全额退款订单；金额=实付-已退款(DONE/SUCCESS)。 */
    private long splitBaseAmount(StoreOrder o) {
        String st = o.getStatus() == null ? "" : o.getStatus();
        if (!"SUCCESS".equals(st) && !"PARTIAL_REFUNDED".equals(st)) {
            throw new BizException(ErrorCode.BAD_REQUEST,
                    "仅支付成功或部分退款的订单可分账（当前状态：" + (st.isEmpty() ? "UNKNOWN" : st) + "）");
        }
        long paid = o.getAmount() == null ? 0L : o.getAmount();
        long refunded = refundMapper.selectList(new LambdaQueryWrapper<Refund>()
                        .eq(Refund::getOrderId, o.getId())
                        .in(Refund::getStatus, "DONE", "SUCCESS"))
                .stream().mapToLong(r -> r.getAmount() == null ? 0L : r.getAmount()).sum();
        long net = paid - refunded;
        if (net <= 0) {
            throw new BizException(ErrorCode.BAD_REQUEST, "订单已全额退款，无可分账金额");
        }
        return net;
    }

    // ==================== F11 异常补偿 ====================

    public RecordVo retry(String id) {
        SplitRecord rec = requireRecord(id);
        if (!"FAILED".equals(rec.getStatus())) throw new BizException(ErrorCode.BAD_REQUEST, "仅失败记录可重试");
        return doCompensate(rec, "RETRY");
    }

    public RecordVo compensate(String id) {
        SplitRecord rec = requireRecord(id);
        // 补偿只允许失败态或超上限异常队列，禁止污染 SUCCESS 记录的 retry_count
        if (!"FAILED".equals(rec.getStatus()) && !"EXCEPTION_QUEUE".equals(rec.getStatus())) {
            throw new BizException(ErrorCode.BAD_REQUEST, "仅失败或待人工处理的分账记录可补偿");
        }
        return doCompensate(rec, "COMPENSATE");
    }

    /** 门店全额退款冲销入口 */
    @Transactional
    public void reverse(String orderId) {
        reverse(orderId, Long.MAX_VALUE, "STORE_REFUND");
    }

    /**
     * 退款冲销：按退款金额对原正向分账按比例分摊，写负向 account_ledger 并回冲余额，
     * 同时落负向 REVERSED 分账记录，保证 accounts.balance == SUM(ledger) 在部分/全额退款后仍成立。
     */
    @Transactional
    public void reverse(String orderId, long amount, String refundId) {
        if (orderId == null || orderId.isBlank() || amount <= 0) return;
        List<SplitRecord> positive = splitMapper.selectList(new LambdaQueryWrapper<SplitRecord>()
                .eq(SplitRecord::getOrderId, orderId).eq(SplitRecord::getStatus, "SUCCESS")
                .orderByAsc(SplitRecord::getId));
        if (positive.isEmpty()) return;
        long positiveTotal = positive.stream().mapToLong(r -> r.getAmount() == null ? 0L : r.getAmount()).sum();
        long alreadyReversed = splitMapper.selectList(new LambdaQueryWrapper<SplitRecord>()
                        .eq(SplitRecord::getOrderId, orderId).eq(SplitRecord::getStatus, "REVERSED"))
                .stream().mapToLong(r -> Math.max(0, -(r.getAmount() == null ? 0L : r.getAmount()))).sum();
        long reverseAmount = Math.min(amount, Math.max(0, positiveTotal - alreadyReversed));
        if (reverseAmount <= 0) return;
        long[] weights = positive.stream().mapToLong(r -> r.getAmount() == null ? 0L : r.getAmount()).toArray();
        long[] parts = allocateByWeights(reverseAmount, weights);
        String bizPrefix = refundId == null || refundId.isBlank() ? "REV" : refundId;
        LocalDateTime now = LocalDateTime.now();
        for (int i = 0; i < positive.size(); i++) {
            if (parts[i] <= 0) continue;
            SplitRecord src = positive.get(i);
            String bizNo = bizPrefix + ":" + src.getId();
            Long exists = ledgerMapper.selectCount(new LambdaQueryWrapper<AccountLedger>()
                    .eq(AccountLedger::getBizType, "SPLIT_REVERSE").eq(AccountLedger::getBizNo, bizNo));
            if (exists != null && exists > 0) continue;
            creditAccount(src.getReceiverAccountId(), -parts[i], "SPLIT_REVERSE", bizNo);
            SplitRecord rev = new SplitRecord();
            rev.setId(newId("SR"));
            rev.setOrderId(orderId);
            rev.setRuleId(src.getRuleId());
            rev.setRuleSnapshot(src.getRuleSnapshot());
            rev.setReceiverAccountId(src.getReceiverAccountId());
            rev.setRatio(src.getRatio());
            rev.setAmount(-parts[i]);
            rev.setStatus("REVERSED");
            rev.setRetryCount(0);
            rev.setCreatedAt(now);
            splitMapper.insert(rev);
        }
        audit("SPLIT_REVERSE", "order", orderId,
                Map.of("amount", reverseAmount, "refundId", bizPrefix));
    }

    /** 最大余数法按权重分摊金额（用于退款冲销） */
    private long[] allocateByWeights(long total, long[] weights) {
        int n = weights.length;
        long sum = Arrays.stream(weights).sum();
        long[] out = new long[n];
        if (n == 0 || sum <= 0) return out;
        double[] rem = new double[n];
        long allocated = 0;
        for (int i = 0; i < n; i++) {
            double exact = total * (double) weights[i] / sum;
            out[i] = (long) Math.floor(exact);
            rem[i] = exact - out[i];
            allocated += out[i];
        }
        long left = total - allocated;
        Integer[] idx = new Integer[n];
        for (int i = 0; i < n; i++) idx[i] = i;
        Arrays.sort(idx, (a, b) -> Double.compare(rem[b], rem[a]));
        for (int k = 0; k < left; k++) out[idx[k % n]] += 1;
        return out;
    }

    private RecordVo doCompensate(SplitRecord rec, String action) {
        int nextRetry = (rec.getRetryCount() == null ? 0 : rec.getRetryCount()) + 1;
        return txTemplate.execute(status -> {
            // 账户解析失败留下的 FAILED 记录：补偿时按规则重新解析账户（账户恢复 ACTIVE 后可自愈）
            if (rec.getReceiverAccountId() == null || rec.getReceiverAccountId().isBlank()) {
                String storeId = orderMapper.selectStoreIdById(rec.getOrderId());
                if (storeId == null || storeId.isBlank()) {
                    throw new BizException(ErrorCode.NOT_FOUND, "订单不存在或缺少门店归属: " + rec.getOrderId());
                }
                List<SplitRuleItem> items = itemMapper.selectList(new LambdaQueryWrapper<SplitRuleItem>()
                        .eq(SplitRuleItem::getRuleId, rec.getRuleId()).orderByAsc(SplitRuleItem::getPriority));
                SplitRuleItem matched = items.stream()
                        .filter(it -> it.getRatio() != null && it.getRatio().equals(rec.getRatio()))
                        .findFirst().orElse(null);
                if (matched == null) {
                    throw new BizException(ErrorCode.NOT_FOUND, "分账规则明细缺失，无法重解析账户: " + rec.getRuleId());
                }
                rec.setReceiverAccountId(resolveReceiverAccount(matched, storeId));
            }
            // 重建流水：仅当该 recId 尚无 SPLIT 流水时补写（避免重复入账）
            Long exists = ledgerMapper.selectCount(new LambdaQueryWrapper<AccountLedger>()
                    .eq(AccountLedger::getBizNo, rec.getId())
                    .eq(AccountLedger::getBizType, "SPLIT"));
            if (exists == null || exists == 0) {
                creditAccount(rec.getReceiverAccountId(), rec.getAmount(), "SPLIT", rec.getId());
            }
            rec.setStatus("SUCCESS");
            rec.setFailReason(null);
            rec.setRetryCount(nextRetry);
            // updateById 默认忽略 null 字段，需用 UpdateWrapper 显式清空补偿成功后的 fail_reason
            splitMapper.update(rec, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<SplitRecord>()
                    .eq(SplitRecord::getId, rec.getId())
                    .set(SplitRecord::getStatus, "SUCCESS")
                    .set(SplitRecord::getFailReason, null)
                    .set(SplitRecord::getRetryCount, nextRetry)
                    .set(SplitRecord::getReceiverAccountId, rec.getReceiverAccountId()));
            audit("SPLIT_" + action, "split_record", rec.getId(),
                    Map.of("orderId", rec.getOrderId(), "amount", rec.getAmount(), "retryCount", nextRetry));
            return toRecordVo(rec, accountNames());
        });
    }

    /** 自动重试：逐租户注入上下文；超限转 EXCEPTION_QUEUE 并写 WARN/审计，供人工处理。 */
    @Scheduled(fixedDelayString = "${split.retry-interval-ms:60000}")
    public void autoRetry() {
        Set<String> tenantIds = activeTenantIds();
        if (tenantIds.isEmpty()) {
            log.warn("分账自动重试跳过：未发现可用租户上下文 traceId={}", TraceContext.newId());
            return;
        }
        long limit = effectiveRetryLimit();
        for (String tenantId : tenantIds) {
            runAsSystemTenant(tenantId, () -> {
                List<SplitRecord> failed = splitMapper.selectList(new LambdaQueryWrapper<SplitRecord>()
                        .eq(SplitRecord::getStatus, "FAILED")
                        .lt(SplitRecord::getRetryCount, limit));
                for (SplitRecord rec : failed) {
                    try {
                        doCompensate(rec, "AUTO_RETRY");
                    } catch (Exception e) {
                        recordRetryFailure(rec.getId(), limit, e.getMessage());
                    }
                }
                // 已超上限但仍在 FAILED 的记录统一转人工队列
                splitMapper.selectList(new LambdaQueryWrapper<SplitRecord>()
                                .eq(SplitRecord::getStatus, "FAILED")
                                .ge(SplitRecord::getRetryCount, limit))
                        .forEach(rec -> markExceptionQueue(rec, rec.getFailReason()));
            });
        }
    }

    /**
     * 自动重试失败计数：以数据库当前 retry_count 为准递增。
     * doCompensate 事务回滚仅回滚数据库，传入的 rec 内存对象可能已被修改，
     * 直接使用该对象会重复累加导致跳号（实际重试次数少于配置上限）。
     */
    private void recordRetryFailure(String recId, long limit, String errMsg) {
        SplitRecord fresh = splitMapper.selectById(recId);
        if (fresh == null || !"FAILED".equals(fresh.getStatus())) return;
        int next = (fresh.getRetryCount() == null ? 0 : fresh.getRetryCount()) + 1;
        fresh.setRetryCount(next);
        fresh.setFailReason(brief(errMsg));
        if (next >= limit) {
            markExceptionQueue(fresh, errMsg);
        } else {
            splitMapper.updateById(fresh);
            log.warn("分账自动重试失败 traceId={} recId={} orderId={} retryCount={} err={}",
                    TraceContext.current(), recId, fresh.getOrderId(), next, fresh.getFailReason());
        }
    }

    private void markExceptionQueue(SplitRecord rec, String reason) {
        if (!"FAILED".equals(rec.getStatus())) return;
        rec.setStatus("EXCEPTION_QUEUE");
        rec.setFailReason(brief(reason == null ? "自动重试超限，需人工处理" : reason));
        splitMapper.updateById(rec);
        log.warn("分账超上限转人工 traceId={} recId={} orderId={} retryCount={} reason={}",
                TraceContext.current(), rec.getId(), rec.getOrderId(), rec.getRetryCount(), rec.getFailReason());
        audit("SPLIT_MANUAL_REVIEW", "split_record", rec.getId(),
                Map.of("orderId", rec.getOrderId(), "retryCount", rec.getRetryCount(),
                        "reason", rec.getFailReason() == null ? "" : rec.getFailReason()));
    }

    /** 扫描启用租户；sys_tenant 为空时兼容从业务表提取实际租户（如 T001），杜绝空租户查询。 */
    private Set<String> activeTenantIds() {
        Set<String> ids = new LinkedHashSet<>();
        try {
            tenantMapper.selectList(new LambdaQueryWrapper<SysTenant>().eq(SysTenant::getStatus, 1))
                    .forEach(t -> ids.add(t.getId()));
        } catch (Exception ignored) { /* 兼容 sys_tenant 表未初始化的环境 */ }
        try {
            jdbcTemplate.queryForList("SELECT DISTINCT tenant_id FROM accounts WHERE tenant_id IS NOT NULL AND tenant_id <> ''", String.class)
                    .forEach(ids::add);
        } catch (Exception ignored) { /* 不影响主流程 */ }
        return ids;
    }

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

    // ==================== F12 指标汇总 ====================

    public OverviewVo overview() {
        List<Account> all = accountMapper.selectList(null);
        long mainBalance = all.stream().filter(a -> "MAIN".equals(a.getType()))
                .mapToLong(a -> a.getBalance() == null ? 0L : a.getBalance()).sum();
        long subCount = all.stream().filter(a -> !"MAIN".equals(a.getType())).count();
        LocalDateTime todayStart = LocalDateTime.now().toLocalDate().atStartOfDay();
        long todaySplit = splitMapper.selectList(new LambdaQueryWrapper<SplitRecord>()
                        .eq(SplitRecord::getStatus, "SUCCESS")
                        .ge(SplitRecord::getCreatedAt, todayStart))
                .stream().mapToLong(r -> r.getAmount() == null ? 0L : r.getAmount()).sum();
        long retrying = splitMapper.selectCount(new LambdaQueryWrapper<SplitRecord>()
                .eq(SplitRecord::getStatus, "FAILED"));
        long manualReview = splitMapper.selectCount(new LambdaQueryWrapper<SplitRecord>()
                .eq(SplitRecord::getStatus, "EXCEPTION_QUEUE"));
        return new OverviewVo(mainBalance, subCount, todaySplit, retrying + manualReview, retrying, manualReview);
    }

    // ==================== 内部工具 ====================

    /** 收益账户入账/冲销：SELECT FOR UPDATE 行锁 + balance_after 逐笔快照，禁止并发丢失更新。 */
    private void creditAccount(String accountId, long delta, String bizType, String bizNo) {
        Account a = accountMapper.selectOne(new LambdaQueryWrapper<Account>()
                .eq(Account::getId, accountId).last("FOR UPDATE"));
        if (a == null) throw new BizException(ErrorCode.NOT_FOUND, "收益账户不存在: " + accountId);
        // 正向分账禁止入停用账户；负向冲销仍允许回冲历史余额，避免退款卡死
        if (delta > 0 && !"ACTIVE".equals(a.getStatus())) {
            throw new BizException(ErrorCode.BAD_REQUEST, "收益账户已停用，入账失败: " + accountId);
        }
        long before = a.getBalance() == null ? 0L : a.getBalance();
        long after = before + delta;
        if (after < 0) throw new BizException(ErrorCode.BAD_REQUEST, "收益账户余额不足，冲销失败: " + accountId);
        AccountLedger ledger = new AccountLedger();
        ledger.setId(newId("LG"));
        ledger.setAccountId(accountId);
        ledger.setDirection(delta >= 0 ? "IN" : "OUT");
        ledger.setAmount(Math.abs(delta));
        ledger.setBalanceAfter(after);
        ledger.setBizType(bizType);
        ledger.setBizNo(bizNo);
        ledger.setCreatedAt(LocalDateTime.now());
        ledgerMapper.insert(ledger);
        a.setBalance(after);
        accountMapper.updateById(a);
    }

    /** 规则校验：三方合计恰好 10000；PLATFORM/HQ 必绑固定账户，STORE 禁止绑固定账户（执行期按订单门店解析）。 */
    private void validateRule(SplitRuleCreateReq req) {
        if (req.name() == null || req.name().isBlank()) throw new BizException(ErrorCode.BAD_REQUEST, "规则名称不能为空");
        normalizeBizType(req.bizType());
        normalizeSubjectScope(req.subjectScope());
        List<ReceiverReq> rs = normalizeReceivers(req.receivers());
        long total = rs.stream().mapToLong(r -> r.ratio() == null ? 0L : r.ratio()).sum();
        if (total != RATIO_TOTAL) throw new BizException(ErrorCode.BAD_REQUEST, "三方比例合计必须为 10000（当前 " + total + "）");
        for (ReceiverReq r : rs) {
            if (r.ratio() == null || r.ratio() < 0) throw new BizException(ErrorCode.BAD_REQUEST, "比例必须为非负整数（万分比）");
            if ("STORE".equals(r.receiverType())) {
                if (r.accountId() != null && !r.accountId().isBlank()) {
                    throw new BizException(ErrorCode.BAD_REQUEST, "门店收益账户按订单所属门店自动匹配，不可绑定固定账户");
                }
            } else {
                if (r.accountId() == null || r.accountId().isBlank()) {
                    throw new BizException(ErrorCode.BAD_REQUEST, "收益方【" + r.receiverType() + "】未指定到账账户");
                }
                requireActiveAccount(r.accountId(), expectedType(r.receiverType()));
            }
        }
    }

    private static String expectedType(String receiverType) {
        return "PLATFORM".equals(receiverType) ? "PLATFORM_FEE" : "PROFIT";
    }

    // ---- F15 规则维度：业务类型（orders.pay_method）+ 主体范围（ALL/TENANT:id/STORE:id）----

    private static String dim(String v) {
        return v == null || v.isBlank() ? "ALL" : v.trim().toUpperCase(Locale.ROOT);
    }

    private static String normalizeBizType(String v) {
        String s = dim(v);
        if (!"ALL".equals(s) && !s.matches("[A-Z0-9_]{1,32}")) {
            throw new BizException(ErrorCode.BAD_REQUEST, "业务类型须为 ALL 或支付方式枚举（如 ALIPAY_QR/SCAN）");
        }
        return s;
    }

    private static String normalizeSubjectScope(String v) {
        String s = dim(v);
        if ("ALL".equals(s)) return s;
        if ((s.startsWith("TENANT:") || s.startsWith("STORE:")) && s.length() > 7
                && !s.substring(s.indexOf(':') + 1).isBlank()) return s;
        throw new BizException(ErrorCode.BAD_REQUEST, "主体范围须为 ALL / TENANT:<租户ID> / STORE:<门店ID>");
    }

    private static boolean ruleMatches(SplitRule rule, StoreOrder order) {
        String biz = dim(rule.getBizType());
        if (!"ALL".equals(biz) && !biz.equalsIgnoreCase(dim(order.getPayMethod()))) return false;
        String scope = dim(rule.getSubjectScope());
        if ("ALL".equals(scope)) return true;
        if (scope.startsWith("TENANT:")) return scope.substring(7).equalsIgnoreCase(dim(order.getTenantId()));
        if (scope.startsWith("STORE:")) return scope.substring(6).equalsIgnoreCase(dim(order.getStoreId()));
        return true;
    }

    private static int ruleSpecificity(SplitRule rule, StoreOrder order) {
        int score = 0;
        if (!"ALL".equals(dim(rule.getBizType()))) score += 1;
        if (!"ALL".equals(dim(rule.getSubjectScope()))) score += 2;
        return score;
    }

    private Account requireActiveAccount(String accountId, String expectedType) {
        Account a = accountMapper.selectById(accountId);
        if (a == null) throw new BizException(ErrorCode.NOT_FOUND, "收益账户不存在: " + accountId);
        if (!"ACTIVE".equals(a.getStatus())) throw new BizException(ErrorCode.BAD_REQUEST, "收益账户已停用: " + accountId);
        if (!expectedType.equals(a.getType())) {
            throw new BizException(ErrorCode.BAD_REQUEST, "收益账户类型不匹配: " + accountId + " 应为 " + expectedType);
        }
        return a;
    }

    /** 按 B 口径解析收益账户：PLATFORM/HQ 取规则明细固定账户；STORE 按订单所属门店动态匹配。 */
    private String resolveReceiverAccount(SplitRuleItem item, String storeId) {
        String type = item.getReceiverType();
        if ("STORE".equals(type)) {
            List<Account> candidates = accountMapper.selectList(new LambdaQueryWrapper<Account>()
                    .eq(Account::getOwnerId, storeId)
                    .in(Account::getType, "STORE_SUB", "SUB_MERCHANT")
                    .eq(Account::getStatus, "ACTIVE"));
            int count = candidates == null ? 0 : candidates.size();
            if (count != 1) {
                throw new BizException(ErrorCode.BAD_REQUEST,
                        "门店 " + storeId + " 未配置唯一 ACTIVE 收益账户（当前 " + count + " 个），分账已回滚");
            }
            return candidates.get(0).getId();
        }
        if (item.getAccountId() == null || item.getAccountId().isBlank()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "规则明细缺少到账账户: " + item.getId());
        }
        requireActiveAccount(item.getAccountId(), expectedType(type));
        return item.getAccountId();
    }

    /** 归一化收益方：校验类型，STORE 由滑块补齐时如未传 ratio 则自动算 10000-其他。 */
    private List<ReceiverReq> normalizeReceivers(List<ReceiverReq> receivers) {
        if (receivers == null || receivers.isEmpty()) throw new BizException(ErrorCode.BAD_REQUEST, "收益方不能为空");
        List<ReceiverReq> list = new ArrayList<>();
        for (ReceiverReq r : receivers) {
            if (r.receiverType() == null || !List.of("PLATFORM", "HQ", "STORE").contains(r.receiverType().trim().toUpperCase()))
                throw new BizException(ErrorCode.BAD_REQUEST, "收益方类型须为 PLATFORM/HQ/STORE");
            list.add(new ReceiverReq(r.receiverType().trim().toUpperCase(), r.accountId(),
                    r.ratio(), r.name()));
        }
        return list;
    }

    private void saveItems(String ruleId, List<ReceiverReq> receivers) {
        List<ReceiverReq> rs = normalizeReceivers(receivers);
        int priority = 1;
        for (ReceiverReq r : rs) {
            SplitRuleItem it = new SplitRuleItem();
            it.setId(newId("SI"));
            it.setRuleId(ruleId);
            it.setReceiverType(r.receiverType());
            it.setRatio(r.ratio());
            it.setFixedAmount(0L);
            it.setAccountId("STORE".equals(r.receiverType()) ? null : r.accountId());
            it.setPriority(priority++);
            it.setCreatedAt(LocalDateTime.now());
            itemMapper.insert(it);
        }
    }

    /** 规则快照用 Jackson 序列化，避免规则名含引号/反斜杠生成非法 JSON */
    private String toSnapshot(SplitRule rule, List<SplitRuleItem> items) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("rule", rule.getName());
        snapshot.put("ruleId", rule.getId());
        snapshot.put("bizType", dim(rule.getBizType()));
        snapshot.put("subjectScope", dim(rule.getSubjectScope()));
        List<Map<String, Object>> details = items.stream().map(it -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("type", it.getReceiverType());
            m.put("ratio", it.getRatio());
            m.put("accountId", it.getAccountId() == null ? "" : it.getAccountId());
            return m;
        }).toList();
        snapshot.put("items", details);
        try {
            return objectMapper.writeValueAsString(snapshot);
        } catch (Exception e) {
            throw new BizException(ErrorCode.SERVER_ERROR, "分账规则快照序列化失败");
        }
    }

    /** 最大余数法分配尾差，强制 sum(amounts) == total，杜绝小额订单 0/0/0 资金丢失 */
    private long[] allocateAmounts(long total, List<SplitRuleItem> items) {
        int n = items.size();
        long[] amounts = new long[n];
        double[] remainders = new double[n];
        long allocated = 0;
        for (int i = 0; i < n; i++) {
            double exact = total * (double) (items.get(i).getRatio() == null ? 0 : items.get(i).getRatio()) / RATIO_TOTAL;
            amounts[i] = (long) Math.floor(exact);
            remainders[i] = exact - amounts[i];
            allocated += amounts[i];
        }
        long left = total - allocated;
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) order[i] = i;
        Arrays.sort(order, (a, b) -> {
            int cmp = Double.compare(remainders[b], remainders[a]);
            return cmp != 0 ? cmp : Integer.compare(
                    items.get(a).getPriority() == null ? 0 : items.get(a).getPriority(),
                    items.get(b).getPriority() == null ? 0 : items.get(b).getPriority());
        });
        for (int k = 0; k < Math.abs(left); k++) {
            amounts[order[k % n]] += left > 0 ? 1 : -1;
        }
        long check = Arrays.stream(amounts).sum();
        if (check != total) throw new BizException(ErrorCode.SERVER_ERROR, "分账金额分配校验失败");
        return amounts;
    }

    private SplitRecord buildRecord(String orderId, String ruleId, String snapshot,
                                    String accountId, int ratio, long amount, LocalDateTime now) {
        SplitRecord rec = new SplitRecord();
        rec.setId(newId("SPL"));
        rec.setOrderId(orderId);
        rec.setRuleId(ruleId);
        rec.setRuleSnapshot(snapshot);
        rec.setReceiverAccountId(accountId);
        rec.setRatio(ratio);
        rec.setAmount(amount);
        rec.setStatus("PENDING");
        rec.setRetryCount(0);
        rec.setCreatedAt(now);
        return rec;
    }

    private List<RecordVo> toVos(List<SplitRecord> records) {
        Map<String, String> names = accountNames();
        return records.stream().map(r -> toRecordVo(r, names)).toList();
    }

    private String brief(String v) {
        if (v == null) return "";
        return v.length() > 240 ? v.substring(0, 240) : v;
    }

    private Map<String, String> accountNames() {
        return accountMapper.selectList(null).stream()
                .collect(Collectors.toMap(Account::getId, a -> a.getName(), (a, b) -> a));
    }

    private AccountVo toAccountVo(Account a) {
        return new AccountVo(a.getId(), a.getName(), a.getType(), a.getOwnerId(), a.getParentId(),
                a.getBalance(), a.getStatus());
    }

    private LedgerVo toLedgerVo(AccountLedger l) {
        return new LedgerVo(l.getId(), l.getAccountId(), l.getDirection(), l.getAmount(),
                l.getBalanceAfter(), l.getBizType(), l.getBizNo(), TimeUtil.fmt(l.getCreatedAt()));
    }

    private RecordVo toRecordVo(SplitRecord r, Map<String, String> names) {
        return new RecordVo(r.getId(), r.getOrderId(), r.getReceiverAccountId(),
                names.get(r.getReceiverAccountId()), r.getRatio(), r.getAmount(), r.getStatus(),
                r.getRuleSnapshot(), r.getFailReason(), r.getRetryCount(), TimeUtil.fmt(r.getCreatedAt()));
    }

    private List<AccountNodeVo> buildTree(String parentId, Map<String, List<Account>> byParent) {
        return byParent.getOrDefault(parentId, List.of()).stream()
                .map(a -> new AccountNodeVo(a.getId(), a.getName(), a.getType(), a.getOwnerId(), a.getParentId(),
                        a.getBalance(), a.getStatus(), buildTree(a.getId(), byParent)))
                .toList();
    }

    private SplitRule requireRule(String id) {
        if (id == null || id.isBlank()) throw new BizException(ErrorCode.BAD_REQUEST, "规则ID不能为空");
        SplitRule r = ruleMapper.selectById(id);
        if (r == null) throw new BizException(ErrorCode.NOT_FOUND, "规则不存在");
        return r;
    }

    private SplitRecord requireRecord(String id) {
        if (id == null || id.isBlank()) throw new BizException(ErrorCode.BAD_REQUEST, "记录ID不能为空");
        SplitRecord r = splitMapper.selectById(id);
        if (r == null) throw new BizException(ErrorCode.NOT_FOUND, "分账记录不存在");
        return r;
    }

    private long effectiveRetryLimit() {
        return retryLimit > 0 ? retryLimit : RETRY_LIMIT_DEFAULT;
    }

    private String currentUserId() {
        return AuthContext.get() == null ? "system" : AuthContext.get().getId();
    }

    private void audit(String action, String targetType, String targetId, Map<String, Object> detail) {
        auditService.record(action, targetType, targetId, detail);
    }

    private LocalDateTime parseDate(String s) {
        if (s == null || s.isBlank()) return null;
        try { return LocalDateTime.parse(s.replace('Z', ' ').replace("T", " ").substring(0, 19).replace(' ', 'T')); }
        catch (Exception e) { throw new BizException(ErrorCode.BAD_REQUEST, "时间格式须为 yyyy-MM-dd HH:mm:ss 或 ISO8601"); }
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
