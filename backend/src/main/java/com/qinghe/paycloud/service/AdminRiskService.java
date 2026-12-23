package com.qinghe.paycloud.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.qinghe.paycloud.auth.AuthContext;
import com.qinghe.paycloud.common.AuditService;
import com.qinghe.paycloud.common.BizException;
import com.qinghe.paycloud.common.ErrorCode;
import com.qinghe.paycloud.common.TimeUtil;
import com.qinghe.paycloud.dto.AdminRiskDtos.PageVo;
import com.qinghe.paycloud.dto.AdminRiskDtos.RiskAlertAckReq;
import com.qinghe.paycloud.dto.AdminRiskDtos.RiskAlertVo;
import com.qinghe.paycloud.dto.AdminRiskDtos.RiskListSaveReq;
import com.qinghe.paycloud.dto.AdminRiskDtos.RiskListVo;
import com.qinghe.paycloud.dto.AdminRiskDtos.RiskRuleSaveReq;
import com.qinghe.paycloud.dto.AdminRiskDtos.RiskRuleStatusReq;
import com.qinghe.paycloud.dto.AdminRiskDtos.RiskRuleVo;
import com.qinghe.paycloud.entity.RiskAlert;
import com.qinghe.paycloud.entity.RiskList;
import com.qinghe.paycloud.entity.RiskRule;
import com.qinghe.paycloud.entity.StoreStaff;
import com.qinghe.paycloud.entity.SysUser;
import com.qinghe.paycloud.mapper.RiskAlertMapper;
import com.qinghe.paycloud.mapper.RiskListMapper;
import com.qinghe.paycloud.mapper.RiskRuleMapper;
import com.qinghe.paycloud.mapper.SysUserMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 管理后台 · 10 风控预警业务：风控规则 / 预警事件 / 黑白名单。
 * 租户隔离由 TenantLineInnerInterceptor 注入；写操作事务 + audit_log。
 */
@Service
public class AdminRiskService {

    private static final List<String> ALERT_LEVELS = List.of("WARN", "ERROR", "CRITICAL");
    private static final List<String> HANDLE_STATUSES = List.of("PENDING", "HANDLED", "IGNORED");
    private static final List<String> LIST_TYPES = List.of("BLACK", "WHITE");
    private static final List<String> OBJECT_TYPES = List.of("MEMBER", "USER", "PHONE", "DEVICE");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final RiskRuleMapper riskRuleMapper;
    private final RiskAlertMapper riskAlertMapper;
    private final RiskListMapper riskListMapper;
    private final SysUserMapper sysUserMapper;
    private final AuditService auditService;

    public AdminRiskService(RiskRuleMapper riskRuleMapper, RiskAlertMapper riskAlertMapper,
                            RiskListMapper riskListMapper, SysUserMapper sysUserMapper,
                            AuditService auditService) {
        this.riskRuleMapper = riskRuleMapper;
        this.riskAlertMapper = riskAlertMapper;
        this.riskListMapper = riskListMapper;
        this.sysUserMapper = sysUserMapper;
        this.auditService = auditService;
    }

    // ---------------- 风控规则 ----------------

    public PageVo<RiskRuleVo> listRules(String keyword, Integer status, String alertLevel,
                                        Integer page, Integer pageSize) {
        LambdaQueryWrapper<RiskRule> w = new LambdaQueryWrapper<>();
        String kw = emptyToNull(keyword);
        if (kw != null) {
            w.and(x -> x.like(RiskRule::getName, kw)
                    .or().like(RiskRule::getScenario, kw)
                    .or().like(RiskRule::getConditionThreshold, kw));
        }
        if (status != null) {
            if (status != 0 && status != 1) {
                throw new BizException(ErrorCode.BAD_REQUEST, "状态仅支持 0（停用）或 1（启用）");
            }
            w.eq(RiskRule::getStatus, status);
        }
        String level = optionalEnum(alertLevel, ALERT_LEVELS, "预警级别");
        if (level != null) {
            w.eq(RiskRule::getAlertLevel, level);
        }
        w.orderByDesc(RiskRule::getCreatedAt).orderByAsc(RiskRule::getId);
        List<RiskRuleVo> all = riskRuleMapper.selectList(w).stream().map(this::ruleVo).toList();
        return page(all, page, pageSize);
    }

    @Transactional
    public RiskRuleVo createRule(RiskRuleSaveReq req) {
        if (req == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请求体不能为空");
        }
        StoreStaff current = AuthContext.require();
        String name = required(req.name(), "规则名称不能为空", 64, "规则名称");
        String scenario = required(req.scenario(), "风控场景不能为空", 64, "风控场景");
        String threshold = required(req.conditionThreshold(), "触发条件不能为空", 255, "触发条件");
        String level = requiredEnum(req.alertLevel(), ALERT_LEVELS, "预警级别");
        int status = ruleStatusOrDefault(req.status(), 1);
        if (ruleNameExists(name, null)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "规则名称已存在：" + name);
        }
        RiskRule rule = new RiskRule();
        rule.setId(TimeUtil.newId("rr"));
        rule.setTenantId(current.getTenantId());
        rule.setName(name);
        rule.setScenario(scenario);
        rule.setConditionThreshold(threshold);
        rule.setAlertLevel(level);
        rule.setStatus(status);
        rule.setCreatedAt(LocalDateTime.now());
        riskRuleMapper.insert(rule);
        audit("RISK_RULE_CREATE", "risk_rule", rule.getId(), detail(
                "name", name, "scenario", scenario, "conditionThreshold", threshold,
                "alertLevel", level, "status", status));
        return ruleVo(rule);
    }

    @Transactional
    public RiskRuleVo updateRule(String id, RiskRuleSaveReq req) {
        if (req == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请求体不能为空");
        }
        RiskRule rule = requireRule(id);
        String name = required(req.name(), "规则名称不能为空", 64, "规则名称");
        String scenario = required(req.scenario(), "风控场景不能为空", 64, "风控场景");
        String threshold = required(req.conditionThreshold(), "触发条件不能为空", 255, "触发条件");
        String level = requiredEnum(req.alertLevel(), ALERT_LEVELS, "预警级别");
        int status = req.status() == null
                ? (rule.getStatus() == null ? 1 : rule.getStatus())
                : ruleStatusOrDefault(req.status(), 1);
        if (ruleNameExists(name, id)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "规则名称已存在：" + name);
        }
        riskRuleMapper.update(null, new UpdateWrapper<RiskRule>()
                .eq("id", id)
                .set("name", name)
                .set("scenario", scenario)
                .set("condition_threshold", threshold)
                .set("alert_level", level)
                .set("status", status));
        audit("RISK_RULE_UPDATE", "risk_rule", id, detail(
                "name", name, "scenario", scenario, "conditionThreshold", threshold,
                "alertLevel", level, "status", status));
        return ruleVo(requireRule(id));
    }

    @Transactional
    public RiskRuleVo updateRuleStatus(String id, RiskRuleStatusReq req) {
        requireRule(id);
        Integer status = req == null ? null : req.status();
        if (status == null || (status != 0 && status != 1)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "状态仅支持 0（停用）或 1（启用）");
        }
        riskRuleMapper.update(null, new UpdateWrapper<RiskRule>().eq("id", id).set("status", status));
        audit("RISK_RULE_STATUS", "risk_rule", id, detail("status", status));
        return ruleVo(requireRule(id));
    }

    @Transactional
    public void deleteRule(String id) {
        RiskRule rule = requireRule(id);
        Long refs = riskAlertMapper.selectCount(new LambdaQueryWrapper<RiskAlert>()
                .eq(RiskAlert::getRuleId, id));
        if (refs != null && refs > 0) {
            throw new BizException(ErrorCode.BAD_REQUEST, "该规则存在关联预警，禁止删除，请改为停用");
        }
        riskRuleMapper.deleteById(id);
        audit("RISK_RULE_DELETE", "risk_rule", id, detail(
                "name", rule.getName(), "scenario", rule.getScenario(), "alertLevel", rule.getAlertLevel()));
    }

    // ---------------- 风控预警 ----------------

    public PageVo<RiskAlertVo> listAlerts(String level, String handleStatus, String startDate,
                                          String endDate, String keyword, Integer page, Integer pageSize) {
        LambdaQueryWrapper<RiskAlert> w = new LambdaQueryWrapper<>();
        String lv = optionalEnum(level, ALERT_LEVELS, "预警级别");
        if (lv != null) {
            w.eq(RiskAlert::getLevel, lv);
        }
        String hs = optionalEnum(handleStatus, HANDLE_STATUSES, "处理状态");
        if (hs != null) {
            w.eq(RiskAlert::getHandleStatus, hs);
        }
        LocalDateTime start = parseDate(startDate, false);
        LocalDateTime end = parseDate(endDate, true);
        if (start != null && end != null && start.isAfter(end)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "开始日期不能晚于结束日期");
        }
        if (start != null) {
            w.ge(RiskAlert::getCreatedAt, start);
        }
        if (end != null) {
            w.le(RiskAlert::getCreatedAt, end);
        }
        w.orderByDesc(RiskAlert::getCreatedAt).orderByDesc(RiskAlert::getId);
        List<RiskAlert> rows = riskAlertMapper.selectList(w);
        Map<String, String> ruleNames = ruleNames();
        Map<String, String> userNames = userNames();
        String kw = emptyToNull(keyword);
        List<RiskAlertVo> all = new ArrayList<>();
        for (RiskAlert a : rows) {
            RiskAlertVo vo = alertVo(a, ruleNames, userNames);
            if (kw != null && !alertMatches(vo, kw)) {
                continue;
            }
            all.add(vo);
        }
        return page(all, page, pageSize);
    }

    public RiskAlertVo alertDetail(String id) {
        RiskAlert alert = requireAlert(id);
        return alertVo(alert, ruleNames(), userNames());
    }

    @Transactional
    public RiskAlertVo ackAlert(String id, RiskAlertAckReq req) {
        StoreStaff current = AuthContext.require();
        RiskAlert alert = requireAlertForUpdate(id);
        if (!"PENDING".equals(alert.getHandleStatus())) {
            throw new BizException(ErrorCode.BAD_REQUEST,
                    "该预警已处理，请勿重复处理（当前状态：" + alert.getHandleStatus() + "）");
        }
        String handleStatus = req == null ? null : emptyToNull(req.handleStatus());
        if (handleStatus == null) {
            handleStatus = "HANDLED";
        } else {
            handleStatus = handleStatus.toUpperCase();
            if (!"HANDLED".equals(handleStatus) && !"IGNORED".equals(handleStatus)) {
                throw new BizException(ErrorCode.BAD_REQUEST, "处理结果仅支持 HANDLED 或 IGNORED");
            }
        }
        String remark = req == null ? null : emptyToNull(req.remark());
        if (remark != null && remark.length() > 200) {
            throw new BizException(ErrorCode.BAD_REQUEST, "处理备注不能超过 200 字");
        }
        String extra = remark == null
                ? "处理结果：" + handleStatus
                : "处理结果：" + handleStatus + "；处理备注：" + remark;
        String newDetail = truncate(appendDetail(alert.getDetail(), extra), 512);
        LocalDateTime now = LocalDateTime.now();
        riskAlertMapper.update(null, new UpdateWrapper<RiskAlert>()
                .eq("id", id)
                .set("handle_status", handleStatus)
                .set("handled_by", current.getId())
                .set("handled_at", now)
                .set("detail", newDetail));
        audit("RISK_ALERT_ACK", "risk_alert", id, detail(
                "ruleId", alert.getRuleId(), "handleStatus", handleStatus, "remark", remark,
                "targetType", alert.getTargetType(), "targetId", alert.getTargetId()));
        return alertVo(requireAlert(id), ruleNames(), userNames());
    }

    /** 冻结预警目标：写入 risk_lists BLACK + 预警置 HANDLED，不改会员/员工账号 */
    @Transactional
    public RiskAlertVo freezeAlert(String id) {
        StoreStaff current = AuthContext.require();
        RiskAlert alert = requireAlertForUpdate(id);
        if (!"PENDING".equals(alert.getHandleStatus())) {
            throw new BizException(ErrorCode.BAD_REQUEST,
                    "该预警已处理，无法冻结（当前状态：" + alert.getHandleStatus() + "）");
        }
        String objectType = emptyToNull(alert.getTargetType());
        objectType = objectType == null ? null : objectType.toUpperCase();
        if (objectType == null || !OBJECT_TYPES.contains(objectType)) {
            throw new BizException(ErrorCode.BAD_REQUEST,
                    "预警目标类型不支持冻结：" + (alert.getTargetType() == null ? "空" : alert.getTargetType()));
        }
        String objectValue = emptyToNull(alert.getTargetId());
        if (objectValue == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "预警目标为空，无法冻结");
        }
        Long dup = riskListMapper.selectCount(new LambdaQueryWrapper<RiskList>()
                .eq(RiskList::getListType, "BLACK")
                .eq(RiskList::getObjectType, objectType)
                .eq(RiskList::getObjectValue, objectValue));
        if (dup != null && dup > 0) {
            throw new BizException(ErrorCode.BAD_REQUEST, "该对象已在黑名单中，请勿重复冻结");
        }
        Map<String, String> ruleNames = ruleNames();
        String ruleName = alert.getRuleId() == null ? null : ruleNames.get(alert.getRuleId());
        LocalDateTime now = LocalDateTime.now();
        RiskList list = new RiskList();
        list.setId(TimeUtil.newId("rl"));
        list.setTenantId(current.getTenantId());
        list.setListType("BLACK");
        list.setObjectType(objectType);
        list.setObjectValue(objectValue);
        list.setReason("风控预警冻结：" + (ruleName != null ? ruleName : alert.getId()));
        list.setExpireAt(null);
        list.setCreatedBy(current.getId());
        list.setCreatedAt(now);
        riskListMapper.insert(list);

        String newDetail = truncate(appendDetail(alert.getDetail(),
                "已冻结并加入黑名单（名单ID：" + list.getId() + "）"), 512);
        riskAlertMapper.update(null, new UpdateWrapper<RiskAlert>()
                .eq("id", id)
                .set("handle_status", "HANDLED")
                .set("handled_by", current.getId())
                .set("handled_at", now)
                .set("detail", newDetail));
        audit("RISK_ALERT_FREEZE", "risk_alert", id, detail(
                "ruleId", alert.getRuleId(), "ruleName", ruleName, "targetType", objectType,
                "targetId", objectValue, "listId", list.getId(), "listType", "BLACK"));
        return alertVo(requireAlert(id), ruleNames, userNames());
    }

    // ---------------- 黑白名单 ----------------

    public PageVo<RiskListVo> listLists(String listType, String objectType, String keyword,
                                        Integer page, Integer pageSize) {
        LambdaQueryWrapper<RiskList> w = new LambdaQueryWrapper<>();
        String lt = optionalEnum(listType, LIST_TYPES, "名单类型");
        if (lt != null) {
            w.eq(RiskList::getListType, lt);
        }
        String ot = optionalEnum(objectType, OBJECT_TYPES, "对象类型");
        if (ot != null) {
            w.eq(RiskList::getObjectType, ot);
        }
        String kw = emptyToNull(keyword);
        if (kw != null) {
            w.and(x -> x.like(RiskList::getObjectValue, kw).or().like(RiskList::getReason, kw));
        }
        w.orderByDesc(RiskList::getCreatedAt).orderByDesc(RiskList::getId);
        Map<String, String> userNames = userNames();
        List<RiskListVo> all = riskListMapper.selectList(w).stream()
                .map(l -> listVo(l, userNames)).toList();
        return page(all, page, pageSize);
    }

    @Transactional
    public RiskListVo createList(RiskListSaveReq req) {
        if (req == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请求体不能为空");
        }
        StoreStaff current = AuthContext.require();
        String listType = requiredEnum(req.listType(), LIST_TYPES, "名单类型");
        String objectType = requiredEnum(req.objectType(), OBJECT_TYPES, "对象类型");
        String objectValue = required(req.objectValue(), "对象值不能为空", 128, "对象值");
        String reason = optionalText(req.reason(), 255, "原因");
        LocalDateTime expireAt = parseExpireAt(req.expireAt());
        if (listObjectExists(listType, objectType, objectValue, null)) {
            throw new BizException(ErrorCode.BAD_REQUEST,
                    "该对象已存在于名单中：" + listType + " / " + objectType + " / " + objectValue);
        }
        RiskList list = new RiskList();
        list.setId(TimeUtil.newId("rl"));
        list.setTenantId(current.getTenantId());
        list.setListType(listType);
        list.setObjectType(objectType);
        list.setObjectValue(objectValue);
        list.setReason(reason);
        list.setExpireAt(expireAt);
        list.setCreatedBy(current.getId());
        list.setCreatedAt(LocalDateTime.now());
        riskListMapper.insert(list);
        audit("RISK_LIST_CREATE", "risk_list", list.getId(), detail(
                "listType", listType, "objectType", objectType, "objectValue", objectValue,
                "reason", reason, "expireAt", TimeUtil.fmt(expireAt)));
        return listVo(list, userNames());
    }

    @Transactional
    public RiskListVo updateList(String id, RiskListSaveReq req) {
        if (req == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请求体不能为空");
        }
        RiskList list = requireList(id);
        String listType = requiredEnum(req.listType(), LIST_TYPES, "名单类型");
        String objectType = requiredEnum(req.objectType(), OBJECT_TYPES, "对象类型");
        String objectValue = required(req.objectValue(), "对象值不能为空", 128, "对象值");
        String reason = optionalText(req.reason(), 255, "原因");
        LocalDateTime expireAt = parseExpireAt(req.expireAt());
        if (listObjectExists(listType, objectType, objectValue, id)) {
            throw new BizException(ErrorCode.BAD_REQUEST,
                    "该对象已存在于名单中：" + listType + " / " + objectType + " / " + objectValue);
        }
        riskListMapper.update(null, new UpdateWrapper<RiskList>()
                .eq("id", id)
                .set("list_type", listType)
                .set("object_type", objectType)
                .set("object_value", objectValue)
                .set("reason", reason)
                .set("expire_at", expireAt));
        audit("RISK_LIST_UPDATE", "risk_list", id, detail(
                "listType", listType, "objectType", objectType, "objectValue", objectValue,
                "beforeListType", list.getListType(), "beforeObjectType", list.getObjectType(),
                "beforeObjectValue", list.getObjectValue(),
                "reason", reason, "expireAt", TimeUtil.fmt(expireAt)));
        return listVo(requireList(id), userNames());
    }

    @Transactional
    public void deleteList(String id) {
        RiskList list = requireList(id);
        riskListMapper.deleteById(id);
        audit("RISK_LIST_DELETE", "risk_list", id, detail(
                "listType", list.getListType(), "objectType", list.getObjectType(),
                "objectValue", list.getObjectValue(), "reason", list.getReason()));
    }

    // ---------------- 内部辅助 ----------------

    private RiskRule requireRule(String id) {
        RiskRule rule = id == null || id.isBlank() ? null : riskRuleMapper.selectById(id);
        if (rule == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "风控规则不存在");
        }
        return rule;
    }

    private RiskAlert requireAlert(String id) {
        RiskAlert alert = id == null || id.isBlank() ? null : riskAlertMapper.selectById(id);
        if (alert == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "风控预警不存在");
        }
        return alert;
    }

    private RiskAlert requireAlertForUpdate(String id) {
        if (id == null || id.isBlank()) {
            throw new BizException(ErrorCode.NOT_FOUND, "风控预警不存在");
        }
        RiskAlert alert = riskAlertMapper.selectOne(new LambdaQueryWrapper<RiskAlert>()
                .eq(RiskAlert::getId, id).last("FOR UPDATE"));
        if (alert == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "风控预警不存在");
        }
        return alert;
    }

    private RiskList requireList(String id) {
        RiskList list = id == null || id.isBlank() ? null : riskListMapper.selectById(id);
        if (list == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "黑白名单记录不存在");
        }
        return list;
    }

    private boolean ruleNameExists(String name, String excludeId) {
        LambdaQueryWrapper<RiskRule> w = new LambdaQueryWrapper<RiskRule>().eq(RiskRule::getName, name);
        if (excludeId != null) {
            w.ne(RiskRule::getId, excludeId);
        }
        Long n = riskRuleMapper.selectCount(w);
        return n != null && n > 0;
    }

    private boolean listObjectExists(String listType, String objectType, String objectValue, String excludeId) {
        LambdaQueryWrapper<RiskList> w = new LambdaQueryWrapper<RiskList>()
                .eq(RiskList::getListType, listType)
                .eq(RiskList::getObjectType, objectType)
                .eq(RiskList::getObjectValue, objectValue);
        if (excludeId != null) {
            w.ne(RiskList::getId, excludeId);
        }
        Long n = riskListMapper.selectCount(w);
        return n != null && n > 0;
    }

    private Map<String, String> ruleNames() {
        return riskRuleMapper.selectList(null).stream()
                .collect(Collectors.toMap(RiskRule::getId, RiskRule::getName, (a, b) -> a));
    }

    private Map<String, String> userNames() {
        StoreStaff current = AuthContext.get();
        if (current == null || current.getTenantId() == null) {
            return Map.of();
        }
        return sysUserMapper.selectList(new LambdaQueryWrapper<SysUser>()
                        .eq(SysUser::getTenantId, current.getTenantId())).stream()
                .collect(Collectors.toMap(SysUser::getId,
                        u -> u.getRealName() == null ? u.getUsername() : u.getRealName(),
                        (a, b) -> a));
    }

    private RiskRuleVo ruleVo(RiskRule r) {
        return new RiskRuleVo(r.getId(), r.getName(), r.getScenario(), r.getConditionThreshold(),
                r.getAlertLevel(), r.getStatus() == null ? 0 : r.getStatus(), TimeUtil.fmt(r.getCreatedAt()));
    }

    private RiskAlertVo alertVo(RiskAlert a, Map<String, String> ruleNames, Map<String, String> userNames) {
        return new RiskAlertVo(
                a.getId(), a.getRuleId(),
                a.getRuleId() == null ? null : ruleNames.get(a.getRuleId()),
                a.getLevel(), a.getTargetType(), a.getTargetId(), a.getOrderId(),
                a.getHandleStatus(), a.getHandledBy(),
                a.getHandledBy() == null ? null : userNames.get(a.getHandledBy()),
                TimeUtil.fmt(a.getHandledAt()), a.getDetail(), TimeUtil.fmt(a.getCreatedAt()));
    }

    private RiskListVo listVo(RiskList l, Map<String, String> userNames) {
        return new RiskListVo(
                l.getId(), l.getListType(), l.getObjectType(), l.getObjectValue(), l.getReason(),
                TimeUtil.fmt(l.getExpireAt()), l.getCreatedBy(),
                l.getCreatedBy() == null ? null : userNames.get(l.getCreatedBy()),
                TimeUtil.fmt(l.getCreatedAt()));
    }

    private static boolean alertMatches(RiskAlertVo vo, String keyword) {
        String kw = keyword.toLowerCase();
        return contains(vo.ruleName(), kw) || contains(vo.targetType(), kw)
                || contains(vo.targetId(), kw) || contains(vo.orderId(), kw)
                || contains(vo.detail(), kw) || contains(vo.handledByName(), kw)
                || contains(vo.id(), kw);
    }

    private static boolean contains(String value, String lowerKeyword) {
        return value != null && value.toLowerCase().contains(lowerKeyword);
    }

    private static LocalDateTime parseDate(String raw, boolean endOfDay) {
        String s = emptyToNull(raw);
        if (s == null) {
            return null;
        }
        try {
            String normalized = s.replace('T', ' ');
            if (normalized.length() >= 19) {
                return LocalDateTime.parse(normalized.substring(0, 19), DATE_TIME);
            }
            LocalDate d = LocalDate.parse(normalized);
            return endOfDay ? d.atTime(23, 59, 59) : d.atStartOfDay();
        } catch (Exception e) {
            throw new BizException(ErrorCode.BAD_REQUEST, "日期格式应为 yyyy-MM-dd");
        }
    }

    private static LocalDateTime parseExpireAt(String raw) {
        String s = emptyToNull(raw);
        if (s == null) {
            return null;
        }
        try {
            String normalized = s.replace('T', ' ');
            if (normalized.length() >= 19) {
                return LocalDateTime.parse(normalized.substring(0, 19), DATE_TIME);
            }
            if (normalized.length() == 10) {
                return LocalDate.parse(normalized).atTime(23, 59, 59);
            }
        } catch (Exception ignored) {
        }
        throw new BizException(ErrorCode.BAD_REQUEST, "到期时间格式应为 yyyy-MM-dd HH:mm:ss");
    }

    private static int ruleStatusOrDefault(Integer status, int defaultValue) {
        if (status == null) {
            return defaultValue;
        }
        if (status != 0 && status != 1) {
            throw new BizException(ErrorCode.BAD_REQUEST, "状态仅支持 0（停用）或 1（启用）");
        }
        return status;
    }

    private static String requiredEnum(String raw, List<String> allowed, String label) {
        String v = emptyToNull(raw);
        if (v == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, label + "不能为空");
        }
        v = v.toUpperCase();
        if (!allowed.contains(v)) {
            throw new BizException(ErrorCode.BAD_REQUEST, label + "仅支持：" + String.join(" / ", allowed));
        }
        return v;
    }

    private static String optionalEnum(String raw, List<String> allowed, String label) {
        String v = emptyToNull(raw);
        if (v == null) {
            return null;
        }
        v = v.toUpperCase();
        if (!allowed.contains(v)) {
            throw new BizException(ErrorCode.BAD_REQUEST, label + "仅支持：" + String.join(" / ", allowed));
        }
        return v;
    }

    private static String required(String raw, String emptyMsg, int maxLen, String label) {
        String v = emptyToNull(raw);
        if (v == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, emptyMsg);
        }
        if (v.length() > maxLen) {
            throw new BizException(ErrorCode.BAD_REQUEST, label + "长度不能超过 " + maxLen + " 个字符");
        }
        return v;
    }

    private static String optionalText(String raw, int maxLen, String label) {
        String v = emptyToNull(raw);
        if (v == null) {
            return null;
        }
        if (v.length() > maxLen) {
            throw new BizException(ErrorCode.BAD_REQUEST, label + "长度不能超过 " + maxLen + " 个字符");
        }
        return v;
    }

    private static String appendDetail(String base, String extra) {
        String b = emptyToNull(base);
        if (extra == null || extra.isBlank()) {
            return b;
        }
        return b == null ? extra : b + "；" + extra;
    }

    private static String truncate(String value, int maxLen) {
        return value == null || value.length() <= maxLen ? value : value.substring(0, maxLen);
    }

    private static String emptyToNull(String value) {
        if (value == null) {
            return null;
        }
        String v = value.trim();
        return v.isEmpty() ? null : v;
    }

    /** 内存分页（项目未注册 MyBatis-Plus 分页插件）。 */
    private static <T> PageVo<T> page(List<T> all, Integer page, Integer pageSize) {
        int p = page == null || page < 1 ? 1 : page;
        int size = pageSize == null || pageSize < 1 ? 10 : Math.min(pageSize, 100);
        int from = (int) Math.min((long) (p - 1) * size, all.size());
        int to = (int) Math.min((long) from + size, all.size());
        List<T> rows = all.isEmpty() ? List.of() : new ArrayList<>(all.subList(from, to));
        return new PageVo<>(rows, all.size(), p, size);
    }

    private void audit(String action, String targetType, String targetId, Map<String, Object> detail) {
        auditService.record(action, targetType, targetId, detail);
    }

    private static Map<String, Object> detail(Object... pairs) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            map.put(String.valueOf(pairs[i]), pairs[i + 1]);
        }
        return map;
    }
}
