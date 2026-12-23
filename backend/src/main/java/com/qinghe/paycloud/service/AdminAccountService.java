package com.qinghe.paycloud.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.qinghe.paycloud.auth.AuthContext;
import com.qinghe.paycloud.common.AuditService;
import com.qinghe.paycloud.common.BizException;
import com.qinghe.paycloud.common.ErrorCode;
import com.qinghe.paycloud.common.TimeUtil;
import com.qinghe.paycloud.dto.AdminAccountDtos.*;
import com.qinghe.paycloud.entity.*;
import com.qinghe.paycloud.mapper.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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

    private final AccountMapper accountMapper;
    private final AccountLedgerMapper ledgerMapper;
    private final SplitRuleMapper ruleMapper;
    private final SplitRuleItemMapper itemMapper;
    private final SplitRecordMapper splitMapper;
    private final StoreOrderMapper orderMapper;
    private final AuditService auditService;

    @Value("${split.retry-limit:3}")
    private long retryLimit;

    public AdminAccountService(AccountMapper accountMapper, AccountLedgerMapper ledgerMapper,
                               SplitRuleMapper ruleMapper, SplitRuleItemMapper itemMapper,
                               SplitRecordMapper splitMapper, StoreOrderMapper orderMapper,
                               AuditService auditService) {
        this.accountMapper = accountMapper;
        this.ledgerMapper = ledgerMapper;
        this.ruleMapper = ruleMapper;
        this.itemMapper = itemMapper;
        this.splitMapper = splitMapper;
        this.orderMapper = orderMapper;
        this.auditService = auditService;
    }

    // ==================== F1 规则列表 / 详情 ====================

    public List<RuleVo> listRules() {
        return ruleMapper.selectList(new LambdaQueryWrapper<SplitRule>().orderByDesc(SplitRule::getCreatedAt))
                .stream().map(r -> new RuleVo(r.getId(), r.getName(), r.getStatus(),
                        TimeUtil.fmt(r.getEffectiveAt()), "ACTIVE".equals(r.getStatus()),
                        itemMapper.selectCount(new LambdaQueryWrapper<SplitRuleItem>()
                                .eq(SplitRuleItem::getRuleId, r.getId())).intValue()))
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
                r.getCreatedBy(), TimeUtil.fmt(r.getCreatedAt()), items);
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
        r.setCreatedBy(currentUserId());
        r.setCreatedAt(LocalDateTime.now());
        ruleMapper.insert(r);
        saveItems(id, req.receivers());
        audit("RULE_CREATE", "split_rule", id, Map.of("name", r.getName(), "items", req.receivers().size()));
        return new RuleVo(id, r.getName(), r.getStatus(), TimeUtil.fmt(r.getEffectiveAt()),
                "ACTIVE".equals(r.getStatus()), req.receivers().size());
    }

    @Transactional
    public RuleVo updateRule(String id, SplitRuleCreateReq req) {
        SplitRule r = requireRule(id);
        validateRule(req);
        r.setName(req.name().trim());
        if (req.status() != null && !req.status().isBlank()) r.setStatus(req.status().trim().toUpperCase());
        if (req.effectiveAt() != null) r.setEffectiveAt(parseDate(req.effectiveAt()));
        ruleMapper.updateById(r);
        itemMapper.delete(new LambdaQueryWrapper<SplitRuleItem>().eq(SplitRuleItem::getRuleId, id));
        saveItems(id, req.receivers());
        audit("RULE_UPDATE", "split_rule", id, Map.of("name", r.getName(), "items", req.receivers().size()));
        return new RuleVo(id, r.getName(), r.getStatus(), TimeUtil.fmt(r.getEffectiveAt()),
                "ACTIVE".equals(r.getStatus()), req.receivers().size());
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
                "ACTIVE".equals(r.getStatus()), count);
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

    @Transactional
    public List<RecordVo> execute(String orderId, long amount) {
        if (orderId == null || orderId.isBlank()) throw new BizException(ErrorCode.BAD_REQUEST, "订单ID不能为空");
        if (amount < 0) throw new BizException(ErrorCode.BAD_REQUEST, "金额必须非负（分）");
        // 幂等：单订单只分一次（无 DB 唯一键，业务层先查后写 + 事务）
        List<SplitRecord> existing = splitMapper.selectList(
                new LambdaQueryWrapper<SplitRecord>().eq(SplitRecord::getOrderId, orderId));
        if (!existing.isEmpty()) {
            Map<String, String> names = accountNames();
            return existing.stream().map(r -> toRecordVo(r, names)).toList();
        }
        // 选生效规则：ACTIVE 且 effective_at <= now（或为空），取最新
        LocalDateTime now = LocalDateTime.now();
        List<SplitRule> candidates = ruleMapper.selectList(new LambdaQueryWrapper<SplitRule>()
                .eq(SplitRule::getStatus, "ACTIVE")
                .and(w -> w.isNull(SplitRule::getEffectiveAt)
                        .or().le(SplitRule::getEffectiveAt, now))
                .orderByDesc(SplitRule::getEffectiveAt));
        if (candidates.isEmpty()) throw new BizException(ErrorCode.NOT_FOUND, "无生效的分账规则");
        SplitRule rule = candidates.get(0);
        List<SplitRuleItem> items = itemMapper.selectList(new LambdaQueryWrapper<SplitRuleItem>()
                .eq(SplitRuleItem::getRuleId, rule.getId()).orderByAsc(SplitRuleItem::getPriority));
        if (items.isEmpty()) throw new BizException(ErrorCode.NOT_FOUND, "规则无明细项");
        String storeId = orderMapper.selectStoreIdById(orderId);
        if (storeId == null || storeId.isBlank()) {
            throw new BizException(ErrorCode.NOT_FOUND, "订单不存在或缺少门店归属: " + orderId);
        }

        String ruleSnapshot = toSnapshot(rule, items);
        Map<String, String> names = accountNames();
        List<RecordVo> result = new ArrayList<>();
        for (SplitRuleItem item : items) {
            long amt = Math.round(amount * (double) item.getRatio() / RATIO_TOTAL);
            String accountId = resolveReceiverAccount(item, storeId);
            String recId = newId("SPL");
            SplitRecord rec = new SplitRecord();
            rec.setId(recId);
            rec.setOrderId(orderId);
            rec.setRuleId(rule.getId());
            rec.setRuleSnapshot(ruleSnapshot);
            rec.setReceiverAccountId(accountId);
            rec.setRatio(item.getRatio());
            rec.setAmount(amt);
            rec.setStatus("SUCCESS");
            rec.setRetryCount(0);
            rec.setCreatedAt(now);
            splitMapper.insert(rec);
            // 写收益账户流水并更新余额（IN, biz_type=SPLIT）
            creditAccount(accountId, amt, "SPLIT", recId);
            result.add(toRecordVo(rec, names));
        }
        audit("SPLIT_EXECUTE", "order", orderId, Map.of("amount", amount, "records", result.size(), "rule", rule.getId()));
        return result;
    }

    // ==================== F11 异常补偿 ====================

    @Transactional
    public RecordVo retry(String id) {
        SplitRecord rec = requireRecord(id);
        if (!"FAILED".equals(rec.getStatus())) throw new BizException(ErrorCode.BAD_REQUEST, "仅失败记录可重试");
        return doCompensate(rec, "RETRY");
    }

    @Transactional
    public RecordVo compensate(String id) {
        SplitRecord rec = requireRecord(id);
        return doCompensate(rec, "COMPENSATE");
    }

    private RecordVo doCompensate(SplitRecord rec, String action) {
        int nextRetry = (rec.getRetryCount() == null ? 0 : rec.getRetryCount()) + 1;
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
        splitMapper.updateById(rec);
        audit("SPLIT_" + action, "split_record", rec.getId(),
                Map.of("orderId", rec.getOrderId(), "amount", rec.getAmount(), "retryCount", nextRetry));
        return toRecordVo(rec, accountNames());
    }

    /** 自动重试：扫描 FAILED 且 retry_count < N；超阈值视为异常队列（由 manual compensate 处理）。 */
    @Scheduled(fixedDelayString = "${split.retry-interval-ms:60000}")
    public void autoRetry() {
        List<SplitRecord> failed = splitMapper.selectList(new LambdaQueryWrapper<SplitRecord>()
                .eq(SplitRecord::getStatus, "FAILED")
                .lt(SplitRecord::getRetryCount, effectiveRetryLimit()));
        for (SplitRecord rec : failed) {
            try { doCompensate(rec, "AUTO_RETRY"); }
            catch (Exception ignored) { /* 下一轮重试，超阈值进异常队列 */ }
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
        long pending = splitMapper.selectCount(new LambdaQueryWrapper<SplitRecord>()
                .eq(SplitRecord::getStatus, "FAILED"));
        return new OverviewVo(mainBalance, subCount, todaySplit, pending);
    }

    // ==================== 内部工具 ====================

    /** 收益账户入账：balance_after 逐笔快照，禁止直接改余额（先算新余额，写流水，再更新账户）。 */
    private void creditAccount(String accountId, long amount, String bizType, String bizNo) {
        Account a = accountMapper.selectById(accountId);
        if (a == null) throw new BizException(ErrorCode.NOT_FOUND, "收益账户不存在: " + accountId);
        long before = a.getBalance() == null ? 0L : a.getBalance();
        long after = before + amount;
        AccountLedger ledger = new AccountLedger();
        ledger.setId(newId("LG"));
        ledger.setAccountId(accountId);
        ledger.setDirection("IN");
        ledger.setAmount(amount);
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

    private String toSnapshot(SplitRule rule, List<SplitRuleItem> items) {
        StringBuilder sb = new StringBuilder("{\"rule\":\"").append(rule.getName()).append("\",\"items\":[");
        for (int i = 0; i < items.size(); i++) {
            SplitRuleItem it = items.get(i);
            if (i > 0) sb.append(',');
            sb.append("{\"type\":\"").append(it.getReceiverType()).append("\",\"ratio\":")
                    .append(it.getRatio()).append(",\"accountId\":\"")
                    .append(it.getAccountId() == null ? "" : it.getAccountId()).append("\"}");
        }
        return sb.append("]}").toString();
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
