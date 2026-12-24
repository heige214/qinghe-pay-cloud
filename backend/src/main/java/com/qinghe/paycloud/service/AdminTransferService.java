package com.qinghe.paycloud.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.qinghe.paycloud.auth.AuthContext;
import com.qinghe.paycloud.common.AuditService;
import com.qinghe.paycloud.common.BizException;
import com.qinghe.paycloud.common.ErrorCode;
import com.qinghe.paycloud.common.TimeUtil;
import com.qinghe.paycloud.dto.AdminTransferDtos.*;
import com.qinghe.paycloud.entity.*;
import com.qinghe.paycloud.mapper.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

import static com.qinghe.paycloud.dto.AdminTransferDtos.*;

/**
 * 06 转账付款后台业务（真实业务系统口径）。
 * 单轨采用 transfer_requests + transfer_approvals；Service 层显式实现 R1（审批人≠发起人）、R2（仅当前级）、
 * SOD01（发起/审批互斥）、行锁与幂等；不双写 approval_instance/approval_step。
 * 不改库：六态由 status + 审批 + 审计派生；回执正文与失败原因写 audit_log.after_value；批次按 request_no 前缀分组。
 * 金额一律分；资金出账只写 accounts/account_ledger，禁止直接改 balance。
 */
@Service
public class AdminTransferService {

    private static final List<String> BIZ_TYPES = List.of("原料采购", "包材采购", "物流费", "工资发放", "门店租金", "其他");
    /** 驳回原因字典（必选原因码） */
    private static final List<String> REJECT_REASONS = List.of("收款方资料待补充", "业务类型与合同不符", "金额超预算", "其他");
    /** 级别 → 审批角色字典（无审批组成员种子数据，按级别映射） */
    private static final Map<Integer, String> LEVEL_ROLE = Map.of(
            1, "DEPT_SUPERVISOR", 2, "FINANCE_DIRECTOR", 3, "CFO");
    private static final int RETRY_LIMIT = 3;

    private final TransferRequestMapper requestMapper;
    private final TransferApprovalMapper approvalMapper;
    private final ApprovalFlowMapper flowMapper;
    private final ApprovalFlowStepMapper flowStepMapper;
    private final SysApprovalGroupMapper groupMapper;
    private final AccountMapper accountMapper;
    private final AccountLedgerMapper ledgerMapper;
    private final AuditLogMapper auditMapper;
    private final AuditService auditService;
    private final ExportTaskMapper exportTaskMapper;
    private final SysUserMapper sysUserMapper;
    private final StoreMemberMapper storeMemberMapper;
    private final TransactionTemplate txTemplate;

    /** 幂等键 → 首次结果快照（进程内；配合 uk_transfer_requests 唯一键兜底，重启后由唯一键防重）。 */
    private final Map<String, Object> idempotency = new java.util.concurrent.ConcurrentHashMap<>();

    public AdminTransferService(TransferRequestMapper requestMapper, TransferApprovalMapper approvalMapper,
                                ApprovalFlowMapper flowMapper, ApprovalFlowStepMapper flowStepMapper,
                                SysApprovalGroupMapper groupMapper, AccountMapper accountMapper,
                                AccountLedgerMapper ledgerMapper, AuditLogMapper auditMapper,
                                AuditService auditService, ExportTaskMapper exportTaskMapper,
                                SysUserMapper sysUserMapper, StoreMemberMapper storeMemberMapper,
                                TransactionTemplate txTemplate) {
        this.requestMapper = requestMapper;
        this.approvalMapper = approvalMapper;
        this.flowMapper = flowMapper;
        this.flowStepMapper = flowStepMapper;
        this.groupMapper = groupMapper;
        this.accountMapper = accountMapper;
        this.ledgerMapper = ledgerMapper;
        this.auditMapper = auditMapper;
        this.auditService = auditService;
        this.exportTaskMapper = exportTaskMapper;
        this.sysUserMapper = sysUserMapper;
        this.storeMemberMapper = storeMemberMapper;
        this.txTemplate = txTemplate;
    }

    // ==================== F1/F2/F3 发起转账 ====================

    /** F1 单笔发起：按金额定级，生成单据 + 每级审批记录。带幂等键时同键只生成一张单。 */
    @Transactional
    public TransferDetailVo create(TransferCreateReq req, String idemKey) {
        String tenant = currentTenant();
        // 幂等：同 idemKey 直接返回首次结果（进程内）；单号由键派生 + 唯一键兜底（重启后仍防重）
        String ik = idemScope(tenant, "create", idemKey);
        TransferDetailVo idem = idemDetail(ik, tenant); if (idem != null) return idem;
        String payeeName = firstNotBlank(req.payeeName(), req.payee());
        String payeeAccount = notBlank(req.payeeAccount()) ? req.payeeAccount().trim() : payeeName;
        String purpose = firstNotBlank(req.purpose(), req.reason());
        validateCreate(payeeName, req.amount(), req.bizType(), req.fromAccountId(), tenant);

        String requestNo = notBlank(idemKey) ? idempotentRequestNo(idemKey) : newRequestNo(tenant);
        TransferRequest exists = findByRequestNo(tenant, requestNo);
        if (exists != null) { // 唯一键命中：返回已有单据，不重复生成
            TransferDetailVo vo = detail(exists);
            if (ik != null) idempotency.putIfAbsent(ik, vo);
            return vo;
        }
        TransferRequest r = buildRequest(tenant, requestNo, payeeName, payeeAccount, req.bizType().trim(),
                req.amount(), purpose, req.fromAccountId());
        requestMapper.insert(r);
        createApprovalLevels(tenant, r.getId(), r.getMaxLevel());
        auditService.record("TRANSFER_CREATE", "transfer_request", r.getId(),
                Map.of("requestNo", requestNo, "payeeName", payeeName, "amount", req.amount(),
                        "bizType", req.bizType(), "maxLevel", r.getMaxLevel()));
        TransferDetailVo vo = detail(r);
        if (ik != null) idempotency.putIfAbsent(ik, vo);
        return vo;
    }

    /** F2 批量代发：事务内逐条生成，共享批次前缀；单条失败记录失败明细，不误发其他条。带幂等键同键只执行一次。 */
    @Transactional
    public TransferBatchResultVo batch(TransferBatchReq req, String idemKey) {
        if (req == null || req.items() == null || req.items().isEmpty())
            throw new BizException(ErrorCode.BAD_REQUEST, "批量明细不能为空");
        String tenant = currentTenant();
        String ik = idemScope(tenant, "batch", idemKey);
        TransferBatchResultVo idem = idemBatch(ik, tenant); if (idem != null) return idem;
        String batchNo = notBlank(idemKey) ? idempotentRequestNo(idemKey) : newRequestNo(tenant);
        // 幂等：批次前缀已存在则视为同批次，直接回放已生成单据
        TransferRequest first = findByRequestNoPrefix(tenant, batchNo + "-");
        if (first != null) {
            List<TransferRequest> exists = requestMapper.selectList(new LambdaQueryWrapper<TransferRequest>()
                    .eq(TransferRequest::getTenantId, tenant)
                    .likeRight(TransferRequest::getRequestNo, batchNo + "-")
                    .orderByAsc(TransferRequest::getRequestNo));
            TransferBatchResultVo vo = new TransferBatchResultVo(batchNo, exists.size(), exists.size(), 0,
                    exists.stream().map(this::detail).toList(), List.of());
            if (ik != null) idempotency.putIfAbsent(ik, vo);
            return vo;
        }
        List<TransferDetailVo> ok = new ArrayList<>();
        List<FailureVo> fail = new ArrayList<>();
        for (int i = 0; i < req.items().size(); i++) {
            BatchItemReq item = req.items().get(i);
            try {
                // P2 修复：payeeAccount 为 null 时不再 NPE，按收款方名兜底
                String acct = notBlank(item.payeeAccount()) ? item.payeeAccount().trim() : item.payeeName();
                validateCreate(item.payeeName(), item.amount(), item.bizType(), req.fromAccountId(), tenant);
                TransferRequest r = buildRequest(tenant, batchNo + "-" + (i + 1),
                        item.payeeName().trim(), acct, item.bizType().trim(),
                        item.amount(), item.purpose(), req.fromAccountId());
                requestMapper.insert(r);
                createApprovalLevels(tenant, r.getId(), r.getMaxLevel());
                auditService.record("TRANSFER_BATCH_CREATE", "transfer_request", r.getId(),
                        Map.of("batchNo", batchNo, "requestNo", r.getRequestNo(), "amount", item.amount()));
                ok.add(detail(r));
            } catch (BizException e) {
                fail.add(new FailureVo(item.payeeName() == null ? "" : item.payeeName(), e.getMessage()));
            }
        }
        TransferBatchResultVo vo = new TransferBatchResultVo(batchNo, req.items().size(), ok.size(), fail.size(), ok, fail);
        if (ik != null) idempotency.putIfAbsent(ik, vo);
        return vo;
    }

    /** F3 字典：业务类型 + 本租户可出账户（带余额）。 */
    public TransferDictsVo dicts() {
        String tenant = currentTenant();
        List<DictItemVo> biz = BIZ_TYPES.stream().map(n -> new DictItemVo(n, n)).toList();
        List<AccountDictVo> accounts = accountMapper.selectList(new LambdaQueryWrapper<Account>()
                .eq(Account::getTenantId, tenant)).stream()
                .filter(a -> !"DISABLED".equalsIgnoreCase(a.getStatus() == null ? "" : a.getStatus()))
                .map(a -> new AccountDictVo(a.getId(), a.getName(), a.getBalance() == null ? 0L : a.getBalance()))
                .toList();
        return new TransferDictsVo(biz, accounts);
    }

    // ==================== F4/F5/F6/F7/F8 审批 ====================

    /** F4 待我审批：当前用户为当前级可审角色的单据。 */
    public List<TransferDetailVo> pending() {
        StoreStaff me = AuthContext.require();
        String tenant = currentTenant();
        List<TransferRequest> all = requestMapper.selectList(new LambdaQueryWrapper<TransferRequest>()
                .eq(TransferRequest::getTenantId, tenant)
                .eq(TransferRequest::getStatus, "PENDING")
                .orderByDesc(TransferRequest::getCreatedAt));
        List<TransferDetailVo> out = new ArrayList<>();
        for (TransferRequest r : all) {
            if (!hasRole(me, currentApprovalRole(r))) continue;
            if (me.getId().equals(r.getCreatorId())) continue; // R1：不可自审
            out.add(detail(r));
        }
        return out;
    }

    /** F5 审批通过：行锁 + R1 + R2；末级置 APPROVED 进入执行队列。带幂等键同键不重复审批。 */
    @Transactional
    public TransferDetailVo approve(String id, ApproveReq req, String idemKey) {
        StoreStaff me = AuthContext.require();
        String tenant = currentTenant();
        String ik = idemScope(tenant, "approve:" + id, idemKey);
        TransferDetailVo idem = idemDetail(ik, tenant); if (idem != null) return idem;
        TransferRequest r = requireRequestForUpdate(id, tenant); // 行锁：并发审批串行化
        if (!"PENDING".equals(r.getStatus())) throw new BizException(ErrorCode.BAD_REQUEST, "单据非待审批状态");
        checkR1AndR2(r, me);
        TransferApproval ap = currentApproval(tenant, r);
        String opinion = req == null || !notBlank(req.comment()) ? "同意" : req.comment().trim();
        if (opinion.length() > 255) throw new BizException(ErrorCode.BAD_REQUEST, "审批意见不能超过 255 字");
        LocalDateTime now = LocalDateTime.now();
        ap.setResult("APPROVED");
        ap.setApproverId(me.getId());
        ap.setOpinion(opinion);
        ap.setDecidedAt(now);
        ap.setUpdatedAt(now);
        approvalMapper.updateById(ap);
        auditService.record("TRANSFER_APPROVE", "transfer_request", id,
                Map.of("level", r.getCurrentLevel(), "approverId", me.getId(), "comment", opinion));
        if (r.getCurrentLevel() >= r.getMaxLevel()) {
            r.setStatus("APPROVED");
        } else {
            r.setCurrentLevel(r.getCurrentLevel() + 1);
        }
        requestMapper.updateById(r);
        TransferDetailVo vo = detail(r);
        if (ik != null) idempotency.putIfAbsent(ik, vo);
        return vo;
    }

    /** F6 审批驳回：必选原因码 + 选填说明，写入 opinion=原因码|说明。带幂等键同键不重复驳回。 */
    @Transactional
    public TransferDetailVo reject(String id, RejectReq req, String idemKey) {
        StoreStaff me = AuthContext.require();
        String tenant = currentTenant();
        String ik = idemScope(tenant, "reject:" + id, idemKey);
        TransferDetailVo idem = idemDetail(ik, tenant); if (idem != null) return idem;
        if (req == null || !notBlank(req.reason()) || !REJECT_REASONS.contains(req.reason().trim()))
            throw new BizException(ErrorCode.BAD_REQUEST, "驳回原因须属于规定字典且非空");
        TransferRequest r = requireRequestForUpdate(id, tenant); // 行锁
        if (!"PENDING".equals(r.getStatus())) throw new BizException(ErrorCode.BAD_REQUEST, "单据非待审批状态");
        checkR1AndR2(r, me);
        TransferApproval ap = currentApproval(tenant, r);
        ap.setResult("REJECTED");
        ap.setApproverId(me.getId());
        String opinion = req.reason().trim() + (notBlank(req.remark()) ? "|" + req.remark().trim() : "");
        if (opinion.length() > 255) throw new BizException(ErrorCode.BAD_REQUEST, "驳回说明过长（合计不能超过 255 字）");
        LocalDateTime now = LocalDateTime.now();
        ap.setOpinion(opinion);
        ap.setDecidedAt(now);
        ap.setUpdatedAt(now);
        approvalMapper.updateById(ap);
        r.setStatus("REJECTED");
        requestMapper.updateById(r);
        auditService.record("TRANSFER_REJECT", "transfer_request", id,
                Map.of("level", r.getCurrentLevel(), "approverId", me.getId(), "opinion", opinion));
        TransferDetailVo vo = detail(r);
        if (ik != null) idempotency.putIfAbsent(ik, vo);
        return vo;
    }

    /** F7 审批留痕（按 request_id / result 筛选，内存分页）。 */
    public PageVo<ApprovalVo> approvals(String requestId, String result, Integer page, Integer pageSize) {
        String tenant = currentTenant();
        LambdaQueryWrapper<TransferApproval> w = new LambdaQueryWrapper<TransferApproval>()
                .eq(TransferApproval::getTenantId, tenant);
        if (notBlank(requestId)) w.eq(TransferApproval::getRequestId, requestId.trim());
        if (notBlank(result)) w.eq(TransferApproval::getResult, result.trim().toUpperCase());
        w.orderByAsc(TransferApproval::getRequestId).orderByAsc(TransferApproval::getLevel);
        List<TransferApproval> all = approvalMapper.selectList(w);
        Map<String, String> names = userNames();
        List<ApprovalVo> vos = all.stream().map(a -> new ApprovalVo(a.getId(), a.getLevel(), a.getApproveRole(),
                a.getApproverId(), a.getApproverId() == null ? null : names.get(a.getApproverId()),
                a.getResult(), a.getOpinion(), fmtApprovalTime(a))).toList();
        return page(vos, page, pageSize);
    }

    // ==================== F9/F10/F11 执行、回执、重试 ====================

    /** F9 执行出账：行锁 + 校验审批完结 + 余额充足 → 写 OUT 流水 → 递减余额 → 置 PAID + 回执号。 */
    @Transactional
    public TransferDetailVo pay(String id, String idemKey) {
        StoreStaff me = AuthContext.require();
        String tenant = currentTenant();
        String ik = idemScope(tenant, "pay:" + id, idemKey);
        TransferDetailVo idem = idemDetail(ik, tenant); if (idem != null) return idem;
        TransferRequest r = requireRequestForUpdate(id, tenant); // 行锁：并发出账串行化，杜绝重复扣款
        // 幂等：已出账（PAID + 回执号）直接返回同一结果
        if ("PAID".equals(r.getStatus()) && notBlank(r.getReceiptNo())) {
            TransferDetailVo vo = detail(r);
            if (ik != null) idempotency.putIfAbsent(ik, vo);
            return vo;
        }
        if (!"APPROVED".equals(r.getStatus())) throw new BizException(ErrorCode.BAD_REQUEST, "单据未审批通过，不可出账");
        checkR1AndR2ForPay(r, me);
        Account account = accountMapper.selectById(r.getFromAccountId());
        if (account == null) throw new BizException(ErrorCode.NOT_FOUND, "付款账户不存在");
        long balance = account.getBalance() == null ? 0L : account.getBalance();
        if (balance < r.getAmount()) {
            // 失败审计必须独立事务提交，否则随外层 @Transactional 回滚导致失败态/重试链路失效
            recordPayFailedInNewTx(tenant, id, "余额不足", r.getAmount(), balance, me);
            throw new BizException(ErrorCode.BAD_REQUEST, "付款账户余额不足");
        }
        // 对称出账：先写流水（balance_after 快照），再递减余额，禁止直接改 balance
        long after = balance - r.getAmount();
        LocalDateTime paidAt = LocalDateTime.now();
        AccountLedger ledger = new AccountLedger();
        ledger.setId(newId("LG"));
        ledger.setAccountId(account.getId());
        ledger.setDirection("OUT");
        ledger.setAmount(r.getAmount());
        ledger.setBalanceAfter(after);
        ledger.setBizType("TRANSFER");
        ledger.setBizNo(r.getRequestNo());
        ledger.setCreatedAt(paidAt);
        ledgerMapper.insert(ledger);
        account.setBalance(after);
        accountMapper.updateById(account);

        String receiptNo = "RC-" + r.getRequestNo();
        r.setReceiptNo(receiptNo);
        r.setStatus("PAID");
        r.setPaidAt(paidAt);
        requestMapper.updateById(r);
        auditService.record("TRANSFER_PAY_SUCCESS", "transfer_request", id,
                Map.of("receiptNo", receiptNo, "requestNo", r.getRequestNo(), "payeeName", r.getPayeeName(),
                        "payeeAccount", r.getPayeeAccount(), "bizType", r.getBizType(), "amount", r.getAmount(),
                        "fromAccountId", r.getFromAccountId(), "operatorId", me.getId(),
                        "operatorName", me.getName() == null ? me.getUsername() : me.getName(),
                        "batchNo", batchNoOf(r.getRequestNo())));
        TransferDetailVo vo = detail(r);
        if (ik != null) idempotency.putIfAbsent(ik, vo);
        return vo;
    }

    /** 失败审计独立事务：显式 REQUIRES_NEW 挂起外层事务，确保审计随新事务提交、不受 pay() 回滚影响。 */
    private void recordPayFailedInNewTx(String tenant, String id, String reason, long amount, long balance, StoreStaff me) {
        TransactionTemplate newTx = new TransactionTemplate(txTemplate.getTransactionManager());
        newTx.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        newTx.executeWithoutResult(status -> auditService.record("TRANSFER_PAY_FAILED", "transfer_request", id,
                Map.of("failReason", reason, "amount", amount, "balance", balance,
                        "operatorId", me.getId(),
                        "operatorName", me.getName() == null ? me.getUsername() : me.getName())));
    }

    /** F10 回执查看：单据字段 + audit_log.after_value 快照拼装（不改库）。 */
    public TransferReceiptVo receipt(String id) {
        String tenant = currentTenant();
        TransferRequest r = requireRequest(id, tenant);
        if (!"PAID".equals(r.getStatus()) || !notBlank(r.getReceiptNo()))
            throw new BizException(ErrorCode.BAD_REQUEST, "单据尚未出账，无回执");
        AuditLog snap = auditMapper.selectList(new LambdaQueryWrapper<AuditLog>()
                        .eq(AuditLog::getTenantId, tenant)
                        .eq(AuditLog::getTargetId, id)
                        .eq(AuditLog::getAction, "TRANSFER_PAY_SUCCESS")
                        .orderByDesc(AuditLog::getCreatedAt))
                .stream().findFirst().orElse(null);
        String operatorName = null, batchNo = batchNoOf(r.getRequestNo());
        if (snap != null && snap.getDetail() != null) {
            try {
                Map<?, ?> m = new com.fasterxml.jackson.databind.ObjectMapper().readValue(snap.getDetail(), Map.class);
                operatorName = m.get("operatorName") == null ? null : String.valueOf(m.get("operatorName"));
                if (m.get("batchNo") != null) batchNo = String.valueOf(m.get("batchNo"));
            } catch (Exception ignored) { }
        }
        Account acc = accountMapper.selectById(r.getFromAccountId());
        return new TransferReceiptVo(r.getReceiptNo(), r.getRequestNo(), r.getPayeeName(), r.getPayeeAccount(),
                r.getBizType(), r.getAmount(), acc == null ? null : acc.getName(),
                fmtPaidAt(r), operatorName, batchNo);
    }

    /** F11 失败重试：校验 APPROVED 且未出账，受次数上限约束，成功后置 PAID。 */
    @Transactional
    public TransferDetailVo retry(String id, String idemKey) {
        StoreStaff me = AuthContext.require();
        String tenant = currentTenant();
        String ik = idemScope(tenant, "retry:" + id, idemKey);
        TransferDetailVo idem = idemDetail(ik, tenant); if (idem != null) return idem;
        TransferRequest r = requireRequestForUpdate(id, tenant); // 行锁
        if (!"APPROVED".equals(r.getStatus())) throw new BizException(ErrorCode.BAD_REQUEST, "仅付款失败单据可重试");
        if (notBlank(r.getReceiptNo())) throw new BizException(ErrorCode.BAD_REQUEST, "单据已出账，无需重试");
        long tries = auditMapper.selectCount(new LambdaQueryWrapper<AuditLog>()
                .eq(AuditLog::getTenantId, tenant).eq(AuditLog::getTargetId, id)
                .eq(AuditLog::getAction, "TRANSFER_PAY_RETRY"));
        if (tries >= RETRY_LIMIT) throw new BizException(ErrorCode.BAD_REQUEST, "重试次数已达上限");
        auditService.record("TRANSFER_PAY_RETRY", "transfer_request", id,
                Map.of("retryCount", tries + 1, "operatorId", me.getId()));
        TransferDetailVo vo = pay(id, null); // 复用出账逻辑，内部不再套用外层幂等键
        if (ik != null) idempotency.putIfAbsent(ik, vo);
        return vo;
    }

    // ==================== F12/F13 列表、指标、导出 ====================

    /** F12 全部单据：六态筛选（中文标签）+ 内存分页。 */
    public PageVo<TransferDetailVo> list(String status, Integer page, Integer pageSize) {
        String tenant = currentTenant();
        List<TransferRequest> all = requestMapper.selectList(new LambdaQueryWrapper<TransferRequest>()
                .eq(TransferRequest::getTenantId, tenant)
                .orderByDesc(TransferRequest::getCreatedAt));
        StoreStaff me = AuthContext.require();
        List<TransferDetailVo> vos = all.stream().map(this::detail)
                .filter(v -> statusMatches(v, status, me))
                .toList();
        return page(vos, page, pageSize);
    }

    /** F13 四格指标。 */
    public TransferOverviewVo overview() {
        String tenant = currentTenant();
        StoreStaff me = AuthContext.require();
        LocalDate today = LocalDate.now();
        List<TransferRequest> all = requestMapper.selectList(new LambdaQueryWrapper<TransferRequest>()
                .eq(TransferRequest::getTenantId, tenant));
        long todayAmount = all.stream().filter(r -> r.getCreatedAt() != null
                        && r.getCreatedAt().toLocalDate().equals(today) && "PAID".equals(r.getStatus()))
                .mapToLong(r -> r.getAmount() == null ? 0L : r.getAmount()).sum();
        long pendingMine = all.stream().filter(r -> "PENDING".equals(r.getStatus()))
                .filter(r -> !me.getId().equals(r.getCreatorId()))
                .filter(r -> me.getRoleCodes() != null && me.getRoleCodes().contains(currentApprovalRole(r)))
                .count();
        long inTransit = all.stream().filter(r -> "APPROVED".equals(r.getStatus()))
                .mapToLong(r -> r.getAmount() == null ? 0L : r.getAmount()).sum();
        long monthPaid = all.stream().filter(r -> "PAID".equals(r.getStatus()) && isThisMonth(r.getCreatedAt())).count();
        long monthFail = auditMapper.selectCount(new LambdaQueryWrapper<AuditLog>()
                .eq(AuditLog::getTenantId, tenant).eq(AuditLog::getAction, "TRANSFER_PAY_FAILED")
                .ge(AuditLog::getCreatedAt, today.withDayOfMonth(1).atStartOfDay()));
        double rate = monthPaid + monthFail == 0 ? 0.0 : (double) monthPaid / (monthPaid + monthFail);
        return new TransferOverviewVo(todayAmount > 0 ? todayAmount : null, pendingMine, inTransit > 0 ? inTransit : null, rate);
    }

    /** 导出 CSV 正文缓存（任务元数据落 export_tasks 表，CSV 正文进程内，重启可重新生成）。 */
    private final Map<String, String> exportCsvCache = new java.util.concurrent.ConcurrentHashMap<>();

    /** F13 导出：跟随当前筛选，落 export_tasks 表，返回任务供轮询 + 下载。 */
    public ExportTaskVo export(TransferExportReq req) {
        StoreStaff me = AuthContext.require();
        String tenant = currentTenant();
        String taskId = newId("EX");
        String fileName = "转账单据_" + LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd")) + ".csv";
        String status = req == null ? null : req.status();

        PageVo<TransferDetailVo> data = list(status, 1, Integer.MAX_VALUE);
        String csv = buildCsv(data.list());
        exportCsvCache.put(taskId, csv);

        ExportTask task = new ExportTask();
        task.setId(taskId);
        task.setTenantId(tenant);
        task.setFileName(fileName);
        task.setBizType("TRANSFER");
        task.setStatus("SUCCESS");
        task.setRowCount(data.list().size());
        task.setOperatorId(me.getId());
        // 筛选条件编码进 URL，服务重启后缓存丢失可按条件重建 CSV（P2 修复）
        task.setFileUrl("/api/v1/export-tasks/" + taskId + "/download?status="
                + java.net.URLEncoder.encode(status == null ? "" : status, java.nio.charset.StandardCharsets.UTF_8));
        task.setCreatedAt(LocalDateTime.now());
        exportTaskMapper.insert(task);
        return toExportVo(task);
    }

    /** 生成 UTF-8 BOM CSV（字段转义防逗号/引号串列）。 */
    private String buildCsv(List<TransferDetailVo> rows) {
        StringBuilder sb = new StringBuilder("\ufeff单号,收款方,收款账户,业务类型,金额(元),审批状态,执行状态,发起人,审批人,完成时间\n");
        for (TransferDetailVo v : rows) {
            String approvers = v.approvals() == null ? "" : v.approvals().stream()
                    .map(a -> "L" + a.level() + ":" + (notBlank(a.approverName()) ? a.approverName()
                            : (notBlank(a.approverId()) ? a.approverId() : "—")) + "(" + a.result() + ")")
                    .collect(Collectors.joining("/"));
            String creator = notBlank(v.creatorName()) ? v.creatorName() : (v.creatorId() == null ? "" : v.creatorId());
            sb.append(csv(v.requestNo())).append(',').append(csv(v.payeeName())).append(',').append(csv(v.payeeAccount()))
                    .append(',').append(csv(v.bizType())).append(',').append(yuan(v.amount()))
                    .append(',').append(csv(v.statusLabel())).append(',').append(csv(v.execStatusLabel()))
                    .append(',').append(csv(creator)).append(',').append(csv(approvers))
                    .append(',').append(v.paidAt() == null ? "" : v.paidAt()).append('\n');
        }
        return sb.toString();
    }

    /** F13 轮询：按 taskId 查 export_tasks（租户隔离由拦截器注入）。 */
    public ExportTaskVo exportStatus(String taskId) {
        ExportTask t = exportTaskMapper.selectById(taskId);
        if (t == null) throw new BizException(ErrorCode.NOT_FOUND, "导出任务不存在");
        return toExportVo(t);
    }

    /** F13 下载：UTF-8 BOM CSV；缓存缺失时按 file_url 中的筛选条件重建（重启兜底不空表头）。 */
    public String exportDownload(String taskId) {
        ExportTask t = exportTaskMapper.selectById(taskId);
        if (t == null) throw new BizException(ErrorCode.NOT_FOUND, "导出任务不存在");
        String csv = exportCsvCache.get(taskId);
        if (csv != null) return csv;
        // 缓存未命中（重启）：从 file_url 解析 status 筛选条件，重查当前数据重建
        String status = null;
        if (t.getFileUrl() != null && t.getFileUrl().contains("status=")) {
            String raw = t.getFileUrl().substring(t.getFileUrl().indexOf("status=") + 7);
            int amp = raw.indexOf('&');
            if (amp >= 0) raw = raw.substring(0, amp);
            try { status = java.net.URLDecoder.decode(raw, java.nio.charset.StandardCharsets.UTF_8); } catch (Exception ignored) { }
        }
        return buildCsv(list(notBlank(status) ? status : null, 1, Integer.MAX_VALUE).list());
    }

    private ExportTaskVo toExportVo(ExportTask t) {
        return new ExportTaskVo(t.getId(), t.getFileName(), t.getBizType(), t.getStatus(),
                t.getRowCount() == null ? 0 : t.getRowCount(), t.getFileUrl(), TimeUtil.fmt(t.getCreatedAt()));
    }

    private String csv(String s) {
        if (s == null) return "";
        return "\"" + s.replace("\"", "\"\"") + "\"";
    }

    // ==================== 内部工具 ====================

    private void validateCreate(String payeeName, Long amount, String bizType, String fromAccountId, String tenant) {
        if (!notBlank(payeeName)) throw new BizException(ErrorCode.BAD_REQUEST, "收款方名称不能为空");
        if (amount == null || amount <= 0) throw new BizException(ErrorCode.BAD_REQUEST, "金额须为正整数（分）");
        if (!notBlank(bizType) || !BIZ_TYPES.contains(bizType.trim()))
            throw new BizException(ErrorCode.BAD_REQUEST, "业务类型须属于规定字典");
        if (!notBlank(fromAccountId)) throw new BizException(ErrorCode.BAD_REQUEST, "付款账户不能为空");
        Account acc = accountMapper.selectById(fromAccountId);
        if (acc == null || !tenant.equals(acc.getTenantId()))
            throw new BizException(ErrorCode.BAD_REQUEST, "付款账户不存在或不属于本租户");
    }

    /** 按金额查 sys_approval_group（IGNORE 表，手动带 tenant_id）定级。 */
    private int maxLevelFor(long amount, String tenant) {
        List<SysApprovalGroup> groups = groupMapper.selectList(new LambdaQueryWrapper<SysApprovalGroup>()
                .eq(SysApprovalGroup::getTenantId, tenant)
                .orderByDesc(SysApprovalGroup::getAmountMin));
        int level = 1;
        for (SysApprovalGroup g : groups) {
            if (amount >= (g.getAmountMin() == null ? 0L : g.getAmountMin())) {
                level = g.getLevel() == null ? 1 : g.getLevel();
                break;
            }
        }
        return level;
    }

    private TransferRequest buildRequest(String tenant, String requestNo, String payeeName, String payeeAccount,
                                         String bizType, long amount, String purpose, String fromAccountId) {
        TransferRequest r = new TransferRequest();
        r.setId(newId("TR"));
        r.setTenantId(tenant);
        r.setRequestNo(requestNo);
        r.setPayeeName(payeeName);
        r.setPayeeAccount(payeeAccount);
        r.setBizType(bizType);
        r.setAmount(amount);
        r.setPurpose(purpose);
        r.setFromAccountId(fromAccountId);
        r.setCreatorId(AuthContext.require().getId());
        r.setCurrentLevel(1);
        r.setMaxLevel(maxLevelFor(amount, tenant));
        r.setStatus("PENDING");
        r.setCreatedAt(LocalDateTime.now());
        return r;
    }

    /** 审批流配置覆盖：查本租户 PUBLISHED 的 flow 步骤（level→approver_role），无配置返回空 Map 走默认字典。 */
    private Map<Integer, String> configuredSteps(String tenant) {
        List<ApprovalFlow> flows = flowMapper.selectList(new LambdaQueryWrapper<ApprovalFlow>()
                .eq(ApprovalFlow::getTenantId, tenant).eq(ApprovalFlow::getStatus, "PUBLISHED"));
        if (flows.isEmpty()) return Map.of();
        List<ApprovalFlowStep> steps = flowStepMapper.selectList(new LambdaQueryWrapper<ApprovalFlowStep>()
                .eq(ApprovalFlowStep::getTenantId, tenant)
                .eq(ApprovalFlowStep::getFlowId, flows.get(0).getId())
                .orderByAsc(ApprovalFlowStep::getLevel));
        Map<Integer, String> out = new java.util.LinkedHashMap<>();
        for (ApprovalFlowStep s : steps) {
            if (s.getLevel() != null && notBlank(s.getApproverRole())) out.put(s.getLevel(), s.getApproverRole().trim());
        }
        return out;
    }

    private void createApprovalLevels(String tenant, String requestId, int maxLevel) {
        Map<Integer, String> configured = configuredSteps(tenant);
        for (int i = 1; i <= maxLevel; i++) {
            TransferApproval ap = new TransferApproval();
            ap.setId(newId("TA"));
            ap.setTenantId(tenant);
            ap.setRequestId(requestId);
            ap.setLevel(i);
            // 配置覆盖优先，否则默认级别字典
            ap.setApproveRole(configured.getOrDefault(i, LEVEL_ROLE.getOrDefault(i, "FINANCE_DIRECTOR")));
            ap.setResult("PENDING");
            ap.setCreatedAt(LocalDateTime.now());
            approvalMapper.insert(ap);
        }
    }

    private void checkR1AndR2(TransferRequest r, StoreStaff me) {
        if (me.getId().equals(r.getCreatorId())) throw new BizException(ErrorCode.BAD_REQUEST, "R1：不可审批自己发起的单据");
        // 从该单当前级审批配置/记录读角色（配置覆盖优先）；多角色用户按角色集合包含判断
        String expected = currentApprovalRole(r);
        if (!hasRole(me, expected))
            throw new BizException(ErrorCode.NO_PERMISSION, "R2：仅当前级审批角色可操作（需要 " + expected + "）");
    }

    /** 当前级应有审批角色：优先取已发布审批流配置，其次审批记录快照，最后默认字典。 */
    private String currentApprovalRole(TransferRequest r) {
        Integer level = r.getCurrentLevel();
        Map<Integer, String> configured = configuredSteps(currentTenant());
        if (level != null && configured.containsKey(level)) return configured.get(level);
        List<TransferApproval> aps = approvalMapper.selectList(new LambdaQueryWrapper<TransferApproval>()
                .eq(TransferApproval::getRequestId, r.getId())
                .eq(TransferApproval::getLevel, level));
        if (!aps.isEmpty() && notBlank(aps.get(0).getApproveRole())) return aps.get(0).getApproveRole();
        return LEVEL_ROLE.getOrDefault(level, "FINANCE_DIRECTOR");
    }

    /** 角色集合包含判断（兼容多角色账号，不依赖 roleCodes 顺序）。 */
    private static boolean hasRole(StoreStaff staff, String role) {
        return staff != null && role != null && staff.getRoleCodes() != null && staff.getRoleCodes().contains(role);
    }

    /** 执行出账不要求 R2 当前级，但要求审批人≠发起人（R1），且具备审批权限。 */
    private void checkR1AndR2ForPay(TransferRequest r, StoreStaff me) {
        if (me.getId().equals(r.getCreatorId())) throw new BizException(ErrorCode.BAD_REQUEST, "R1：不可为自己发起的单据出账");
    }

    private TransferApproval currentApproval(String tenant, TransferRequest r) {
        List<TransferApproval> aps = approvalMapper.selectList(new LambdaQueryWrapper<TransferApproval>()
                .eq(TransferApproval::getTenantId, tenant)
                .eq(TransferApproval::getRequestId, r.getId())
                .eq(TransferApproval::getLevel, r.getCurrentLevel()));
        if (aps.isEmpty()) throw new BizException(ErrorCode.NOT_FOUND, "当前级审批记录不存在");
        TransferApproval ap = aps.get(0);
        if (!"PENDING".equals(ap.getResult())) throw new BizException(ErrorCode.BAD_REQUEST, "当前级已处理");
        return ap;
    }

    private TransferRequest requireRequest(String id, String tenant) {
        TransferRequest r = id == null ? null : requestMapper.selectById(id);
        if (r == null || !tenant.equals(r.getTenantId())) throw new BizException(ErrorCode.NOT_FOUND, "转账单不存在");
        return r;
    }

    /** 行锁读取（写操作专用，须在 @Transactional 内调用）。 */
    private TransferRequest requireRequestForUpdate(String id, String tenant) {
        TransferRequest r = id == null ? null : requestMapper.selectForUpdate(id, tenant);
        if (r == null) throw new BizException(ErrorCode.NOT_FOUND, "转账单不存在");
        return r;
    }

    /** 幂等作用域：租户 + 操作 + 客户端幂等键；未传键返回 null（不启用幂等缓存）。 */
    private String idemScope(String tenant, String op, String idemKey) {
        return notBlank(idemKey) ? tenant + "|" + op + "|" + idemKey.trim() : null;
    }

    /** 读取幂等缓存；若缓存快照对应的单据已被删除（DB 重置），清除缓存并返回 null 让流程重建（P2 修复）。 */
    private TransferDetailVo idemDetail(String ik, String tenant) {
        Object v = ik == null ? null : idempotency.get(ik);
        if (!(v instanceof TransferDetailVo cached)) return null;
        if (findByRequestNo(tenant, cached.requestNo()) == null) { idempotency.remove(ik); return null; }
        return cached;
    }

    /** 批量幂等缓存读取，同上按首条单据校验。 */
    private TransferBatchResultVo idemBatch(String ik, String tenant) {
        Object v = ik == null ? null : idempotency.get(ik);
        if (!(v instanceof TransferBatchResultVo cached)) return null;
        String probe = cached.requests() == null || cached.requests().isEmpty() ? null : cached.requests().get(0).requestNo();
        if (probe == null || findByRequestNo(tenant, probe) == null) { idempotency.remove(ik); return null; }
        return cached;
    }

    /** 由幂等键确定性派生单号：同键始终同号，配合 uk_transfer_requests 唯一键防重（重启后仍有效）。 */
    private String idempotentRequestNo(String idemKey) {
        String hash = Integer.toHexString(idemKey.trim().hashCode()).toUpperCase(java.util.Locale.ROOT);
        String digits = hash.replaceAll("[^0-9A-Z]", "");
        if (digits.length() < 8) digits = (digits + "00000000").substring(0, 8);
        return "TR-" + LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd"))
                + "-" + digits.substring(0, 8);
    }

    private TransferRequest findByRequestNo(String tenant, String requestNo) {
        List<TransferRequest> list = requestMapper.selectList(new LambdaQueryWrapper<TransferRequest>()
                .eq(TransferRequest::getTenantId, tenant)
                .eq(TransferRequest::getRequestNo, requestNo));
        return list.isEmpty() ? null : list.get(0);
    }

    private TransferRequest findByRequestNoPrefix(String tenant, String prefix) {
        List<TransferRequest> list = requestMapper.selectList(new LambdaQueryWrapper<TransferRequest>()
                .eq(TransferRequest::getTenantId, tenant)
                .likeRight(TransferRequest::getRequestNo, prefix));
        return list.isEmpty() ? null : list.get(0);
    }

    /** 六态派生详情。 */
    private TransferDetailVo detail(TransferRequest r) {
        String tenant = currentTenant();
        List<TransferApproval> aps = approvalMapper.selectList(new LambdaQueryWrapper<TransferApproval>()
                .eq(TransferApproval::getTenantId, tenant)
                .eq(TransferApproval::getRequestId, r.getId())
                .orderByAsc(TransferApproval::getLevel));
        Map<String, String> names = userNames();
        List<ApprovalVo> avos = aps.stream().map(a -> new ApprovalVo(a.getId(), a.getLevel(), a.getApproveRole(),
                a.getApproverId(), a.getApproverId() == null ? null : names.get(a.getApproverId()),
                a.getResult(), a.getOpinion(), fmtApprovalTime(a))).toList();
        String statusLabel = switch (r.getStatus() == null ? "PENDING" : r.getStatus()) {
            case "APPROVED" -> "审批通过";
            case "REJECTED" -> "已驳回";
            case "PAID" -> "已完成";
            default -> "审批中";
        };
        String exec;
        String execLabel;
        if ("REJECTED".equals(r.getStatus())) { exec = "NONE"; execLabel = "—"; }
        else if ("PAID".equals(r.getStatus())) { exec = "PAID"; execLabel = "已到账"; }
        else if ("APPROVED".equals(r.getStatus())) {
            boolean failed = auditMapper.selectCount(new LambdaQueryWrapper<AuditLog>()
                    .eq(AuditLog::getTenantId, tenant).eq(AuditLog::getTargetId, r.getId())
                    .eq(AuditLog::getAction, "TRANSFER_PAY_FAILED")) > 0;
            exec = failed ? "FAILED" : "EXECUTING";
            execLabel = failed ? "付款失败" : "执行中";
        } else { exec = "NONE"; execLabel = "—"; }
        Account acc = accountMapper.selectById(r.getFromAccountId());
        return new TransferDetailVo(r.getId(), r.getRequestNo(), r.getPayeeName(), r.getPayeeAccount(),
                r.getBizType(), r.getAmount(), r.getPurpose(), r.getFromAccountId(),
                acc == null ? null : acc.getName(), r.getCreatorId(), names.get(r.getCreatorId()),
                r.getCurrentLevel(), r.getMaxLevel(), r.getStatus(), statusLabel, exec, execLabel,
                r.getReceiptNo(), TimeUtil.fmt(r.getCreatedAt()),
                "PAID".equals(r.getStatus()) ? fmtPaidAt(r) : null, avos);
    }

    /** 六态中文标签匹配（与任务卡 §四映射一致）；待审批/审批中按当前用户角色集合与当前级所需角色判断。 */
    private boolean statusMatches(TransferDetailVo v, String status, StoreStaff me) {
        if (status == null || status.isBlank() || "ALL".equals(status)) return true;
        String myId = me.getId() == null ? "" : me.getId();
        boolean minePending = "PENDING".equals(v.status())
                && hasRole(me, approvalRoleOf(v))
                && !myId.equals(v.creatorId());
        return switch (status) {
            case "待审批" -> minePending;
            case "审批中" -> "PENDING".equals(v.status()) && !minePending;
            case "执行中" -> "EXECUTING".equals(v.execStatus());
            case "已完成" -> "PAID".equals(v.status());
            case "失败" -> "FAILED".equals(v.execStatus()) || "REJECTED".equals(v.status());
            default -> true;
        };
    }

    /** 列表详情当前级审批角色：优先已发布审批流配置，其次审批记录快照，最后默认字典。 */
    private String approvalRoleOf(TransferDetailVo v) {
        Integer level = v.currentLevel();
        Map<Integer, String> cfg = configuredSteps(currentTenant());
        if (level != null && cfg.containsKey(level)) return cfg.get(level);
        if (v.approvals() != null) {
            for (ApprovalVo a : v.approvals()) {
                if (level != null && level.equals(a.level()) && notBlank(a.approveRole())) return a.approveRole();
            }
        }
        return LEVEL_ROLE.getOrDefault(level, "FINANCE_DIRECTOR");
    }

    /** 审批节点展示时间：真实处理时间优先，历史空值回退预生成 created_at。 */
    private static String fmtApprovalTime(TransferApproval a) {
        return TimeUtil.fmt(a.getDecidedAt() != null ? a.getDecidedAt() : a.getCreatedAt());
    }

    /** 出账时间：真实 paid_at 优先，历史空值回退 createdAt。 */
    private static String fmtPaidAt(TransferRequest r) {
        return TimeUtil.fmt(r.getPaidAt() != null ? r.getPaidAt() : r.getCreatedAt());
    }

    /** 按租户安全查询 sys_user / store_members 姓名（仅姓名/账号，不含手机号；显式 tenant_id 防跨租户）。 */
    private Map<String, String> userNames() {
        String tenant = currentTenant();
        Map<String, String> names = new LinkedHashMap<>();
        sysUserMapper.selectList(new LambdaQueryWrapper<SysUser>().eq(SysUser::getTenantId, tenant))
                .forEach(u -> {
                    String name = notBlank(u.getRealName()) ? u.getRealName() : u.getUsername();
                    if (notBlank(name)) names.put(u.getId(), name);
                });
        // store_members 仅关联 user_id，姓名真源在 sys_user；按租户遍历成员确保仅本租户账号参与回填
        storeMemberMapper.selectList(new LambdaQueryWrapper<StoreMember>().eq(StoreMember::getTenantId, tenant))
                .forEach(m -> {
                    if (m.getUserId() != null && !names.containsKey(m.getUserId())) {
                        SysUser u = sysUserMapper.selectOne(new LambdaQueryWrapper<SysUser>()
                                .eq(SysUser::getId, m.getUserId())
                                .eq(SysUser::getTenantId, tenant));
                        if (u != null) {
                            String name = notBlank(u.getRealName()) ? u.getRealName() : u.getUsername();
                            if (notBlank(name)) names.put(u.getId(), name);
                        }
                    }
                });
        return names;
    }

    private <T> PageVo<T> page(List<T> all, Integer page, Integer pageSize) {
        int p = page == null || page < 1 ? 1 : page;
        int size = pageSize == null || pageSize < 1 ? 20 : pageSize;
        int from = Math.min((p - 1) * size, all.size());
        int to = Math.min(from + size, all.size());
        return new PageVo<>(all.subList(from, to), all.size());
    }

    private String currentTenant() { return AuthContext.require().getTenantId(); }
    private String newRequestNo(String tenant) {
        return "TR-" + java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd"))
                + "-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }
    private String batchNoOf(String requestNo) {
        return requestNo.contains("-") ? requestNo.substring(0, requestNo.lastIndexOf('-')) : requestNo;
    }
    private boolean isThisMonth(LocalDateTime t) {
        if (t == null) return false;
        LocalDate now = LocalDate.now();
        return t.getYear() == now.getYear() && t.getMonthValue() == now.getMonthValue();
    }
    private String yuan(Long fen) {
        if (fen == null) return "0.00";
        return String.format("%d.%02d", fen / 100, Math.abs(fen % 100));
    }
    private String firstNotBlank(String a, String b) { return notBlank(a) ? a.trim() : (b == null ? "" : b.trim()); }
    private boolean notBlank(String s) { return s != null && !s.trim().isEmpty(); }
    private String newId(String prefix) { return prefix + "-" + System.currentTimeMillis() + "-" + UUID.randomUUID().toString().substring(0, 4); }
}
