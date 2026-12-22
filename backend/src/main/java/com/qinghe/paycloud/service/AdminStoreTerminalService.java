package com.qinghe.paycloud.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.qinghe.paycloud.auth.AuthContext;
import com.qinghe.paycloud.common.AuditService;
import com.qinghe.paycloud.common.BizException;
import com.qinghe.paycloud.common.ErrorCode;
import com.qinghe.paycloud.common.TimeUtil;
import com.qinghe.paycloud.dto.AdminStoreTerminalDtos.DeviceItemVo;
import com.qinghe.paycloud.dto.AdminStoreTerminalDtos.DeviceSaveReq;
import com.qinghe.paycloud.dto.AdminStoreTerminalDtos.DeviceStatusReq;
import com.qinghe.paycloud.dto.AdminStoreTerminalDtos.PageVo;
import com.qinghe.paycloud.dto.AdminStoreTerminalDtos.StoreDetailVo;
import com.qinghe.paycloud.dto.AdminStoreTerminalDtos.StoreItemVo;
import com.qinghe.paycloud.dto.AdminStoreTerminalDtos.StoreMemberCreateReq;
import com.qinghe.paycloud.dto.AdminStoreTerminalDtos.StoreMemberUpdateReq;
import com.qinghe.paycloud.dto.AdminStoreTerminalDtos.StoreMemberVo;
import com.qinghe.paycloud.dto.AdminStoreTerminalDtos.StoreSaveReq;
import com.qinghe.paycloud.dto.AdminStoreTerminalDtos.TerminalEventVo;
import com.qinghe.paycloud.entity.Device;
import com.qinghe.paycloud.entity.ProductStore;
import com.qinghe.paycloud.entity.Store;
import com.qinghe.paycloud.entity.StoreMember;
import com.qinghe.paycloud.entity.StoreOrder;
import com.qinghe.paycloud.entity.StoreStaff;
import com.qinghe.paycloud.entity.SysUser;
import com.qinghe.paycloud.entity.SysUserRole;
import com.qinghe.paycloud.entity.TerminalEvent;
import com.qinghe.paycloud.mapper.DeviceMapper;
import com.qinghe.paycloud.mapper.ProductStoreMapper;
import com.qinghe.paycloud.mapper.StoreMapper;
import com.qinghe.paycloud.mapper.StoreMemberMapper;
import com.qinghe.paycloud.mapper.StoreOrderMapper;
import com.qinghe.paycloud.mapper.StoreStaffMapper;
import com.qinghe.paycloud.mapper.SysUserMapper;
import com.qinghe.paycloud.mapper.SysUserRoleMapper;
import com.qinghe.paycloud.mapper.TerminalEventMapper;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 管理后台 · 07 门店与终端（只读）。
 * 租户隔离由 TenantConfig 在 SQL 层自动注入 tenant_id；管理员 storeId 可空，不按门店写死。
 * 不改动门店端 DeviceService / StaffService / StoreDtos，仅只读复用实体与 Mapper。
 */
@Service
public class AdminStoreTerminalService {

    private static final int DEFAULT_PAGE_SIZE = 10;
    private static final int MAX_PAGE_SIZE = 100;

    /** 门店列显式清单：Store 实体未映射 status 列（exist=false），只读查询走 selectMaps */
    private static final String[] STORE_COLUMNS = {
            "id", "code", "name", "type", "address", "region_id", "status", "sold_out_date", "today_amount", "created_at"
    };

    private final StoreMapper storeMapper;
    private final DeviceMapper deviceMapper;
    private final StoreStaffMapper staffMapper;
    private final StoreMemberMapper storeMemberMapper;
    private final TerminalEventMapper terminalEventMapper;
    private final StoreOrderMapper orderMapper;
    private final ProductStoreMapper productStoreMapper;
    private final SysUserMapper sysUserMapper;
    private final SysUserRoleMapper sysUserRoleMapper;
    private final AuditService auditService;
    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    private static final String DEFAULT_MEMBER_PASSWORD = "123456";

    public AdminStoreTerminalService(StoreMapper storeMapper, DeviceMapper deviceMapper,
                                     StoreStaffMapper staffMapper, StoreMemberMapper storeMemberMapper,
                                     TerminalEventMapper terminalEventMapper, StoreOrderMapper orderMapper,
                                     ProductStoreMapper productStoreMapper, SysUserMapper sysUserMapper,
                                     SysUserRoleMapper sysUserRoleMapper, AuditService auditService) {
        this.storeMapper = storeMapper;
        this.deviceMapper = deviceMapper;
        this.staffMapper = staffMapper;
        this.storeMemberMapper = storeMemberMapper;
        this.terminalEventMapper = terminalEventMapper;
        this.orderMapper = orderMapper;
        this.productStoreMapper = productStoreMapper;
        this.sysUserMapper = sysUserMapper;
        this.sysUserRoleMapper = sysUserRoleMapper;
        this.auditService = auditService;
    }

    // ---------------- 门店 ----------------

    public PageVo<StoreItemVo> listStores(String keyword, String status, Integer page, Integer pageSize) {
        int p = normalizePage(page);
        int size = normalizePageSize(pageSize);

        String kw = trimToNull(keyword);
        String st = trimToNull(status);
        String upperStatus = null;
        if (st != null) {
            upperStatus = st.toUpperCase();
            if (!"OPEN".equals(upperStatus) && !"CLOSED".equals(upperStatus) && !"SUSPENDED".equals(upperStatus)) {
                throw new BizException(10001, "门店状态仅支持 OPEN / CLOSED / SUSPENDED");
            }
        }

        // Store 实体 status 标记 exist=false，条件与列均用原始列名
        QueryWrapper<Store> countWrapper = new QueryWrapper<>();
        if (kw != null) {
            countWrapper.and(q -> q.like("code", kw).or().like("name", kw));
        }
        if (upperStatus != null) {
            countWrapper.eq("status", upperStatus);
        }
        Long totalValue = storeMapper.selectCount(countWrapper);
        long total = totalValue == null ? 0 : totalValue;

        QueryWrapper<Store> listWrapper = new QueryWrapper<>();
        if (kw != null) {
            listWrapper.and(q -> q.like("code", kw).or().like("name", kw));
        }
        if (upperStatus != null) {
            listWrapper.eq("status", upperStatus);
        }
        listWrapper.select(STORE_COLUMNS)
                .orderByAsc("id")
                .last("LIMIT " + size + " OFFSET " + ((long) (p - 1) * size));
        List<Map<String, Object>> rows = storeMapper.selectMaps(listWrapper);

        List<StoreItemVo> list = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            list.add(new StoreItemVo(
                    str(row.get("id")),
                    str(row.get("code")),
                    str(row.get("name")),
                    str(row.get("type")),
                    str(row.get("address")),
                    str(row.get("region_id")),
                    str(row.get("status")),
                    formatDate(row.get("sold_out_date")),
                    toLong(row.get("today_amount")),
                    formatDateTime(row.get("created_at"))
            ));
        }
        return new PageVo<>(list, total, p, size);
    }

    public StoreDetailVo storeDetail(String id) {
        Map<String, Object> row = requireStoreRow(id);
        String storeId = str(row.get("id"));

        Long orderCount = orderMapper.selectCount(new LambdaQueryWrapper<StoreOrder>()
                .eq(StoreOrder::getStoreId, storeId));
        Long memberCount = storeMemberMapper.selectCount(new LambdaQueryWrapper<StoreMember>()
                .eq(StoreMember::getStoreId, storeId));
        Long deviceCount = deviceMapper.selectCount(new LambdaQueryWrapper<Device>()
                .eq(Device::getStoreId, storeId));

        return new StoreDetailVo(
                storeId,
                str(row.get("code")),
                str(row.get("name")),
                str(row.get("type")),
                str(row.get("address")),
                str(row.get("region_id")),
                str(row.get("status")),
                formatDate(row.get("sold_out_date")),
                toLong(row.get("today_amount")),
                formatDateTime(row.get("created_at")),
                orderCount == null ? 0 : orderCount,
                memberCount == null ? 0 : memberCount,
                deviceCount == null ? 0 : deviceCount
        );
    }

    public PageVo<StoreMemberVo> listStoreMembers(String storeId, Integer page, Integer pageSize) {
        requireStoreRow(storeId);
        int p = normalizePage(page);
        int size = normalizePageSize(pageSize);

        LambdaQueryWrapper<StoreMember> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(StoreMember::getStoreId, storeId);
        Long totalValue = storeMemberMapper.selectCount(wrapper);
        long total = totalValue == null ? 0 : totalValue;

        wrapper.orderByAsc(StoreMember::getCreatedAt).orderByAsc(StoreMember::getId)
                .last("LIMIT " + size + " OFFSET " + ((long) (p - 1) * size));
        List<StoreMember> links = storeMemberMapper.selectList(wrapper);
        Map<String, StoreStaff> users = loadUsers(links.stream().map(StoreMember::getUserId).toList());

        List<StoreMemberVo> list = links.stream().map(link -> {
            StoreStaff user = link.getUserId() == null ? null : users.get(link.getUserId());
            String createdAt = link.getCreatedAt() != null
                    ? TimeUtil.fmt(link.getCreatedAt())
                    : (user == null ? null : TimeUtil.fmt(user.getCreatedAt()));
            return new StoreMemberVo(
                    link.getUserId(),
                    user == null ? null : user.getUsername(),
                    user == null ? null : user.getName(),
                    user == null ? null : user.getPhone(),
                    link.getInStoreRole(),
                    user == null || user.getStatus() == null ? 0 : user.getStatus(),
                    createdAt
            );
        }).toList();
        return new PageVo<>(list, total, p, size);
    }

    // ---------------- 终端设备 ----------------

    public PageVo<DeviceItemVo> listDevices(String keyword, String storeId, String status, String type,
                                            Integer page, Integer pageSize) {
        int p = normalizePage(page);
        int size = normalizePageSize(pageSize);

        String kw = trimToNull(keyword);
        String sid = trimToNull(storeId);
        String st = trimToNull(status);
        String upperStatus = null;
        if (st != null) {
            upperStatus = st.toUpperCase();
            if (!"ONLINE".equals(upperStatus) && !"OFFLINE".equals(upperStatus)) {
                throw new BizException(10001, "设备状态仅支持 ONLINE / OFFLINE");
            }
        }
        String tp = trimToNull(type);
        String upperType = null;
        if (tp != null) {
            upperType = tp.toUpperCase();
            if (!"POS".equals(upperType) && !"QRCODE".equals(upperType) && !"TABLET".equals(upperType)
                    && !"PAD".equals(upperType) && !"PRINTER".equals(upperType)) {
                throw new BizException(10001, "设备类型仅支持 POS / QRCODE / TABLET / PRINTER");
            }
        }

        LambdaQueryWrapper<Device> countWrapper = new LambdaQueryWrapper<>();
        if (kw != null) {
            countWrapper.and(q -> q.like(Device::getName, kw).or().like(Device::getCode, kw));
        }
        if (sid != null) {
            countWrapper.eq(Device::getStoreId, sid);
        }
        if (upperStatus != null) {
            countWrapper.eq(Device::getStatus, upperStatus);
        }
        if (upperType != null) {
            if ("TABLET".equals(upperType) || "PAD".equals(upperType)) {
                countWrapper.in(Device::getType, List.of("TABLET", "PAD"));
            } else {
                countWrapper.eq(Device::getType, upperType);
            }
        }
        Long totalValue = deviceMapper.selectCount(countWrapper);
        long total = totalValue == null ? 0 : totalValue;

        countWrapper.orderByAsc(Device::getId)
                .last("LIMIT " + size + " OFFSET " + ((long) (p - 1) * size));
        List<Device> rows = deviceMapper.selectList(countWrapper);
        Map<String, Store> stores = loadStores(rows.stream().map(Device::getStoreId).toList());

        List<DeviceItemVo> list = rows.stream().map(d -> {
            Store store = d.getStoreId() == null ? null : stores.get(d.getStoreId());
            return new DeviceItemVo(
                    d.getId(),
                    d.getStoreId(),
                    store == null ? null : store.getName(),
                    d.getName(),
                    d.getType(),
                    d.getCode(),
                    d.getStatus(),
                    TimeUtil.fmt(d.getLastActive()),
                    TimeUtil.fmt(d.getCreatedAt())
            );
        }).toList();
        return new PageVo<>(list, total, p, size);
    }

    public List<TerminalEventVo> deviceEvents(String deviceId) {
        Device device = deviceMapper.selectById(deviceId);
        if (device == null) {
            throw new BizException(30031, "设备不存在");
        }
        List<TerminalEvent> events = terminalEventMapper.selectList(new LambdaQueryWrapper<TerminalEvent>()
                .eq(TerminalEvent::getTerminalId, device.getId())
                .orderByDesc(TerminalEvent::getCreatedAt)
                .orderByDesc(TerminalEvent::getId));
        return events.stream().map(e -> new TerminalEventVo(
                e.getId(),
                e.getEventType(),
                e.getLevel(),
                e.getDetail(),
                TimeUtil.fmt(e.getCreatedAt())
        )).toList();
    }

    // ---------------- 门店写接口 ----------------

    @Transactional
    public StoreDetailVo createStore(StoreSaveReq req) {
        if (req == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请求体不能为空");
        }
        StoreStaff current = AuthContext.require();
        String code = required(req.code(), "门店编码不能为空", 64);
        String name = required(req.name(), "门店名称不能为空", 128);
        String type = normalizeStoreType(req.type(), "DIRECT");
        String status = normalizeStoreStatus(req.status(), "OPEN");
        if (storeCodeExists(code, null)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "门店编码已存在：" + code);
        }
        String id = TimeUtil.newId("S");
        LocalDateTime now = LocalDateTime.now();
        Store store = new Store();
        store.setId(id);
        store.setTenantId(current.getTenantId());
        store.setCode(code);
        store.setName(name);
        store.setType(type);
        store.setAddress(emptyToNull(req.address()));
        store.setRegionId(emptyToNull(req.regionId()));
        store.setTodayAmount(0L);
        store.setCreatedAt(now);
        storeMapper.insert(store);
        updateStoreStatusColumn(id, status);
        audit("STORE_CREATE", "store", id, detail(
                "code", code, "name", name, "type", type, "status", status));
        return storeDetail(id);
    }

    @Transactional
    public StoreDetailVo updateStore(String id, StoreSaveReq req) {
        if (req == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请求体不能为空");
        }
        requireStoreRow(id);
        String code = required(req.code(), "门店编码不能为空", 64);
        String name = required(req.name(), "门店名称不能为空", 128);
        String type = normalizeStoreType(req.type(), null);
        String status = normalizeStoreStatus(req.status(), null);
        if (storeCodeExists(code, id)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "门店编码已存在：" + code);
        }
        UpdateWrapper<Store> wrapper = new UpdateWrapper<>();
        wrapper.eq("id", id)
                .set("code", code)
                .set("name", name)
                .set("address", emptyToNull(req.address()))
                .set("region_id", emptyToNull(req.regionId()));
        if (type != null) {
            wrapper.set("type", type);
        }
        if (status != null) {
            wrapper.set("status", status);
        }
        storeMapper.update(null, wrapper);
        audit("STORE_UPDATE", "store", id, detail(
                "code", code, "name", name, "type", type, "status", status));
        return storeDetail(id);
    }

    @Transactional
    public void deleteStore(String id) {
        Map<String, Object> row = requireStoreRow(id);
        long members = countOrZero(storeMemberMapper.selectCount(new LambdaQueryWrapper<StoreMember>()
                .eq(StoreMember::getStoreId, id)));
        long orders = countOrZero(orderMapper.selectCount(new LambdaQueryWrapper<StoreOrder>()
                .eq(StoreOrder::getStoreId, id)));
        long devices = countOrZero(deviceMapper.selectCount(new LambdaQueryWrapper<Device>()
                .eq(Device::getStoreId, id)));
        long products = countOrZero(productStoreMapper.selectCount(new LambdaQueryWrapper<ProductStore>()
                .eq(ProductStore::getStoreId, id)));
        if (members > 0 || orders > 0 || devices > 0 || products > 0) {
            throw new BizException(ErrorCode.BAD_REQUEST,
                    "门店存在关联数据，禁止删除（成员 " + members + "，订单 " + orders
                            + "，设备 " + devices + "，商品适用 " + products + "）");
        }
        storeMapper.deleteById(id);
        audit("STORE_DELETE", "store", id, detail(
                "code", str(row.get("code")), "name", str(row.get("name"))));
    }

    // ---------------- 门店成员写接口 ----------------

    @Transactional
    public StoreMemberVo createStoreMember(String storeId, StoreMemberCreateReq req) {
        if (req == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请求体不能为空");
        }
        requireStoreRow(storeId);
        StoreStaff current = AuthContext.require();
        String tenant = current.getTenantId();
        String realName = required(req.realName(), "姓名不能为空", 64);
        String phone = required(req.phone(), "手机号不能为空", 20);
        String inStoreRole = normalizeInStoreRole(req.inStoreRole(), "CLERK");

        Long exists = sysUserMapper.selectCount(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getTenantId, tenant)
                .eq(SysUser::getUsername, phone));
        if (exists != null && exists > 0) {
            throw new BizException(ErrorCode.PHONE_EXISTS, "该手机号已存在");
        }

        LocalDateTime now = LocalDateTime.now();
        SysUser user = new SysUser();
        user.setId(TimeUtil.newId("u"));
        user.setTenantId(tenant);
        user.setUsername(phone);
        user.setPasswordHash(passwordEncoder.encode(DEFAULT_MEMBER_PASSWORD));
        user.setRealName(realName);
        user.setPhone(phone);
        user.setStoreId(storeId);
        user.setStatus(1);
        user.setPermVersion(1);
        user.setCreatedAt(now);
        sysUserMapper.insert(user);

        StoreMember link = new StoreMember();
        link.setId(TimeUtil.newId("sm"));
        link.setTenantId(tenant);
        link.setStoreId(storeId);
        link.setUserId(user.getId());
        link.setInStoreRole(inStoreRole);
        link.setCreatedAt(now);
        storeMemberMapper.insert(link);

        grantStoreRole(user.getId(), tenant, storeId, inStoreRole, current.getId(), now);
        audit("STORE_MEMBER_CREATE", "store_member", user.getId(), detail(
                "storeId", storeId, "phone", phone, "realName", realName, "inStoreRole", inStoreRole));
        return new StoreMemberVo(user.getId(), user.getUsername(), user.getRealName(), user.getPhone(),
                inStoreRole, 1, TimeUtil.fmt(now));
    }

    @Transactional
    public StoreMemberVo updateStoreMember(String storeId, String userId, StoreMemberUpdateReq req) {
        if (req == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请求体不能为空");
        }
        requireStoreRow(storeId);
        StoreStaff current = AuthContext.require();
        String tenant = current.getTenantId();
        StoreMember link = findStoreMember(storeId, userId);
        if (link == null) {
            throw new BizException(30032, "门店成员不存在");
        }
        SysUser user = requireSysUser(userId, tenant);

        String oldRole = link.getInStoreRole();
        String newRole = req.inStoreRole() == null || req.inStoreRole().isBlank()
                ? oldRole : normalizeInStoreRole(req.inStoreRole(), oldRole);
        Integer newStatus = req.status();
        if (newStatus != null && newStatus != 0 && newStatus != 1) {
            throw new BizException(ErrorCode.BAD_REQUEST, "成员状态仅支持 0 或 1");
        }
        boolean wasActiveManager = "MANAGER".equals(oldRole) && isActive(user);
        boolean downgrade = wasActiveManager && !"MANAGER".equals(newRole);
        boolean disabling = wasActiveManager && newStatus != null && newStatus == 0;
        if ((downgrade || disabling) && countOtherActiveManagers(storeId, userId) == 0) {
            throw new BizException(ErrorCode.BAD_REQUEST, "不能移除或降级最后一名店长");
        }

        boolean roleChanged = !Objects.equals(oldRole, newRole);
        if (roleChanged) {
            storeMemberMapper.update(null, new UpdateWrapper<StoreMember>()
                    .eq("id", link.getId())
                    .set("in_store_role", newRole));
            grantStoreRole(userId, tenant, storeId, newRole, current.getId(), LocalDateTime.now());
            link.setInStoreRole(newRole);
        }
        if (newStatus != null && !Objects.equals(newStatus, user.getStatus())) {
            int nextVersion = (user.getPermVersion() == null ? 1 : user.getPermVersion()) + 1;
            sysUserMapper.update(null, new UpdateWrapper<SysUser>()
                    .eq("id", userId).eq("tenant_id", tenant)
                    .set("status", newStatus)
                    .set("perm_version", nextVersion));
            user.setStatus(newStatus);
            user.setPermVersion(nextVersion);
        }
        audit("STORE_MEMBER_UPDATE", "store_member", userId, detail(
                "storeId", storeId, "oldRole", oldRole, "newRole", newRole, "status", newStatus));
        return new StoreMemberVo(user.getId(), user.getUsername(), user.getRealName(), user.getPhone(),
                newRole, user.getStatus() == null ? 0 : user.getStatus(),
                TimeUtil.fmt(link.getCreatedAt() != null ? link.getCreatedAt() : user.getCreatedAt()));
    }

    @Transactional
    public void deleteStoreMember(String storeId, String userId) {
        requireStoreRow(storeId);
        StoreStaff current = AuthContext.require();
        String tenant = current.getTenantId();
        StoreMember link = findStoreMember(storeId, userId);
        if (link == null) {
            throw new BizException(30032, "门店成员不存在");
        }
        SysUser user = requireSysUser(userId, tenant);
        boolean activeManager = "MANAGER".equals(link.getInStoreRole()) && isActive(user);
        if (activeManager && countOtherActiveManagers(storeId, userId) == 0) {
            throw new BizException(ErrorCode.BAD_REQUEST, "不能移除最后一名店长");
        }
        storeMemberMapper.delete(new LambdaQueryWrapper<StoreMember>()
                .eq(StoreMember::getStoreId, storeId)
                .eq(StoreMember::getUserId, userId));
        long remaining = countOrZero(storeMemberMapper.selectCount(new LambdaQueryWrapper<StoreMember>()
                .eq(StoreMember::getUserId, userId)));
        if (remaining == 0) {
            sysUserRoleMapper.delete(new LambdaQueryWrapper<SysUserRole>()
                    .eq(SysUserRole::getTenantId, tenant)
                    .eq(SysUserRole::getUserId, userId)
                    .in(SysUserRole::getRoleId, List.of("STORE_MANAGER", "STORE_CLERK")));
            int nextVersion = (user.getPermVersion() == null ? 1 : user.getPermVersion()) + 1;
            sysUserMapper.update(null, new UpdateWrapper<SysUser>()
                    .eq("id", userId).eq("tenant_id", tenant)
                    .set("status", 0)
                    .set("perm_version", nextVersion));
        }
        audit("STORE_MEMBER_DELETE", "store_member", userId, detail(
                "storeId", storeId, "phone", user.getPhone(), "inStoreRole", link.getInStoreRole()));
    }

    // ---------------- 终端设备写接口 ----------------

    @Transactional
    public DeviceItemVo createDevice(DeviceSaveReq req) {
        if (req == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请求体不能为空");
        }
        StoreStaff current = AuthContext.require();
        String storeId = required(req.storeId(), "所属门店不能为空", 32);
        requireStoreRow(storeId);
        String name = required(req.name(), "设备名称不能为空", 64);
        String type = normalizeDeviceType(req.type(), true);
        String code = required(req.code(), "设备编号不能为空", 64);
        String status = normalizeDeviceStatus(req.status(), "OFFLINE");
        if (deviceCodeExists(code, null)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "设备编号已存在：" + code);
        }
        String id = TimeUtil.newId("d");
        LocalDateTime now = LocalDateTime.now();
        Device device = new Device();
        device.setId(id);
        device.setTenantId(current.getTenantId());
        device.setStoreId(storeId);
        device.setName(name);
        device.setType(type);
        device.setCode(code);
        device.setStatus(status);
        device.setTodayTradeCount(0);
        if ("ONLINE".equals(status)) {
            device.setLastActive(now);
        }
        device.setCreatedAt(now);
        deviceMapper.insert(device);
        audit("DEVICE_CREATE", "terminal", id, detail(
                "storeId", storeId, "name", name, "type", type, "code", code, "status", status));
        return deviceItem(id);
    }

    @Transactional
    public DeviceItemVo updateDevice(String id, DeviceSaveReq req) {
        if (req == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请求体不能为空");
        }
        requireDevice(id);
        String storeId = required(req.storeId(), "所属门店不能为空", 32);
        requireStoreRow(storeId);
        String name = required(req.name(), "设备名称不能为空", 64);
        String type = normalizeDeviceType(req.type(), true);
        String code = required(req.code(), "设备编号不能为空", 64);
        String status = normalizeDeviceStatus(req.status(), null);
        if (deviceCodeExists(code, id)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "设备编号已存在：" + code);
        }
        UpdateWrapper<Device> wrapper = new UpdateWrapper<>();
        wrapper.eq("id", id)
                .set("store_id", storeId)
                .set("name", name)
                .set("type", type)
                .set("code", code);
        if (status != null) {
            wrapper.set("status", status);
            if ("ONLINE".equals(status)) {
                wrapper.set("last_heartbeat_at", LocalDateTime.now());
            }
        }
        deviceMapper.update(null, wrapper);
        audit("DEVICE_UPDATE", "terminal", id, detail(
                "storeId", storeId, "name", name, "type", type, "code", code, "status", status));
        return deviceItem(id);
    }

    @Transactional
    public DeviceItemVo updateDeviceStatus(String id, DeviceStatusReq req) {
        requireDevice(id);
        String status = normalizeDeviceStatus(req == null ? null : req.status(), null);
        if (status == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "设备状态不能为空");
        }
        UpdateWrapper<Device> wrapper = new UpdateWrapper<>();
        wrapper.eq("id", id).set("status", status);
        if ("ONLINE".equals(status)) {
            wrapper.set("last_heartbeat_at", LocalDateTime.now());
        }
        deviceMapper.update(null, wrapper);
        audit("DEVICE_STATUS", "terminal", id, detail("status", status));
        return deviceItem(id);
    }

    @Transactional
    public void deleteDevice(String id) {
        Device device = requireDevice(id);
        long eventCount = countOrZero(terminalEventMapper.selectCount(new LambdaQueryWrapper<TerminalEvent>()
                .eq(TerminalEvent::getTerminalId, id)));
        terminalEventMapper.delete(new LambdaQueryWrapper<TerminalEvent>()
                .eq(TerminalEvent::getTerminalId, id));
        deviceMapper.deleteById(id);
        audit("DEVICE_DELETE", "terminal", id, detail(
                "name", device.getName(), "code", device.getCode(), "eventsRemoved", eventCount));
    }

    // ---------------- 内部辅助 ----------------

    /** 读取门店原始行（显式列，避开 Store 实体未映射 status 的问题），不存在则抛业务错误 */
    private Map<String, Object> requireStoreRow(String id) {
        String storeId = trimToNull(id);
        if (storeId == null) {
            throw new BizException(30000, "门店不存在");
        }
        QueryWrapper<Store> wrapper = new QueryWrapper<>();
        wrapper.select(STORE_COLUMNS).eq("id", storeId).last("LIMIT 1");
        List<Map<String, Object>> rows = storeMapper.selectMaps(wrapper);
        if (rows == null || rows.isEmpty()) {
            throw new BizException(30000, "门店不存在");
        }
        return rows.get(0);
    }

    private boolean storeCodeExists(String code, String excludeId) {
        QueryWrapper<Store> wrapper = new QueryWrapper<>();
        wrapper.eq("code", code);
        if (excludeId != null) {
            wrapper.ne("id", excludeId);
        }
        return countOrZero(storeMapper.selectCount(wrapper)) > 0;
    }

    private void updateStoreStatusColumn(String id, String status) {
        storeMapper.update(null, new UpdateWrapper<Store>().eq("id", id).set("status", status));
    }

    private StoreMember findStoreMember(String storeId, String userId) {
        return storeMemberMapper.selectOne(new LambdaQueryWrapper<StoreMember>()
                .eq(StoreMember::getStoreId, storeId)
                .eq(StoreMember::getUserId, userId)
                .last("LIMIT 1"));
    }

    private SysUser requireSysUser(String userId, String tenant) {
        SysUser user = sysUserMapper.selectOne(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getId, userId)
                .eq(SysUser::getTenantId, tenant)
                .last("LIMIT 1"));
        if (user == null) {
            throw new BizException(30032, "门店成员不存在");
        }
        return user;
    }

    private static boolean isActive(SysUser user) {
        return user != null && (user.getStatus() == null || user.getStatus() == 1);
    }

    /** 统计同门店其他启用中的店长数量（sys_user 在租户拦截器忽略表内，需显式带 tenant_id） */
    private long countOtherActiveManagers(String storeId, String excludeUserId) {
        String tenant = AuthContext.require().getTenantId();
        List<StoreMember> managers = storeMemberMapper.selectList(new LambdaQueryWrapper<StoreMember>()
                .eq(StoreMember::getStoreId, storeId)
                .eq(StoreMember::getInStoreRole, "MANAGER"));
        List<String> userIds = managers.stream()
                .map(StoreMember::getUserId)
                .filter(Objects::nonNull)
                .filter(uid -> !uid.equals(excludeUserId))
                .distinct()
                .toList();
        if (userIds.isEmpty()) {
            return 0;
        }
        List<SysUser> users = sysUserMapper.selectList(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getTenantId, tenant)
                .in(SysUser::getId, userIds));
        return users.stream().filter(AdminStoreTerminalService::isActive).count();
    }

    private void grantStoreRole(String userId, String tenant, String storeId, String inStoreRole,
                                String operatorId, LocalDateTime now) {
        sysUserRoleMapper.delete(new LambdaQueryWrapper<SysUserRole>()
                .eq(SysUserRole::getTenantId, tenant)
                .eq(SysUserRole::getUserId, userId)
                .in(SysUserRole::getRoleId, List.of("STORE_MANAGER", "STORE_CLERK")));
        SysUserRole grant = new SysUserRole();
        grant.setId(TimeUtil.newId("ur"));
        grant.setTenantId(tenant);
        grant.setUserId(userId);
        grant.setRoleId("MANAGER".equals(inStoreRole) ? "STORE_MANAGER" : "STORE_CLERK");
        grant.setScopeType("STORE");
        grant.setScopeIds("[\"" + storeId + "\"]");
        grant.setGrantedBy(operatorId);
        grant.setGrantedAt(now);
        sysUserRoleMapper.insert(grant);
    }

    private Device requireDevice(String id) {
        Device device = deviceMapper.selectById(id);
        if (device == null) {
            throw new BizException(30031, "设备不存在");
        }
        return device;
    }

    private boolean deviceCodeExists(String code, String excludeId) {
        LambdaQueryWrapper<Device> wrapper = new LambdaQueryWrapper<Device>().eq(Device::getCode, code);
        if (excludeId != null) {
            wrapper.ne(Device::getId, excludeId);
        }
        return countOrZero(deviceMapper.selectCount(wrapper)) > 0;
    }

    private DeviceItemVo deviceItem(String id) {
        Device d = requireDevice(id);
        Store store = d.getStoreId() == null ? null : storeMapper.selectById(d.getStoreId());
        return new DeviceItemVo(
                d.getId(),
                d.getStoreId(),
                store == null ? null : store.getName(),
                d.getName(),
                d.getType(),
                d.getCode(),
                d.getStatus(),
                TimeUtil.fmt(d.getLastActive()),
                TimeUtil.fmt(d.getCreatedAt())
        );
    }

    private static String normalizeStoreType(String value, String defaultValue) {
        String v = trimToNull(value);
        if (v == null) {
            return defaultValue;
        }
        String upper = v.toUpperCase();
        if (!"DIRECT".equals(upper) && !"FRANCHISE".equals(upper)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "门店类型仅支持 DIRECT / FRANCHISE");
        }
        return upper;
    }

    private static String normalizeStoreStatus(String value, String defaultValue) {
        String v = trimToNull(value);
        if (v == null) {
            return defaultValue;
        }
        String upper = v.toUpperCase();
        if (!"OPEN".equals(upper) && !"CLOSED".equals(upper) && !"SUSPENDED".equals(upper)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "门店状态仅支持 OPEN / CLOSED / SUSPENDED");
        }
        return upper;
    }

    private static String normalizeInStoreRole(String value, String defaultValue) {
        String v = trimToNull(value);
        if (v == null) {
            return defaultValue;
        }
        String upper = v.toUpperCase();
        if (!"MANAGER".equals(upper) && !"CLERK".equals(upper)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "店内角色仅支持 MANAGER / CLERK");
        }
        return upper;
    }

    private static String normalizeDeviceType(String value, boolean required) {
        String v = trimToNull(value);
        if (v == null) {
            if (required) {
                throw new BizException(ErrorCode.BAD_REQUEST, "设备类型不能为空");
            }
            return null;
        }
        String upper = v.toUpperCase();
        if (!"POS".equals(upper) && !"QRCODE".equals(upper) && !"TABLET".equals(upper)
                && !"PAD".equals(upper) && !"PRINTER".equals(upper)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "设备类型仅支持 POS / QRCODE / TABLET / PRINTER");
        }
        return upper;
    }

    private static String normalizeDeviceStatus(String value, String defaultValue) {
        String v = trimToNull(value);
        if (v == null) {
            return defaultValue;
        }
        String upper = v.toUpperCase();
        if (!"ONLINE".equals(upper) && !"OFFLINE".equals(upper) && !"DISABLED".equals(upper)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "设备状态仅支持 ONLINE / OFFLINE / DISABLED");
        }
        return upper;
    }

    private static String required(String value, String message, int maxLen) {
        String v = trimToNull(value);
        if (v == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, message);
        }
        if (v.length() > maxLen) {
            throw new BizException(ErrorCode.BAD_REQUEST, message + "（长度不能超过 " + maxLen + "）");
        }
        return v;
    }

    private static String emptyToNull(String value) {
        return trimToNull(value);
    }

    private static long countOrZero(Long value) {
        return value == null ? 0 : value;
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

    private Map<String, StoreStaff> loadUsers(Collection<String> ids) {
        List<String> distinct = ids.stream().filter(Objects::nonNull).distinct().toList();
        if (distinct.isEmpty()) {
            return Map.of();
        }
        List<StoreStaff> users = staffMapper.selectList(new LambdaQueryWrapper<StoreStaff>()
                .in(StoreStaff::getId, distinct));
        Map<String, StoreStaff> map = new HashMap<>();
        for (StoreStaff u : users) {
            map.put(u.getId(), u);
        }
        return map;
    }

    private Map<String, Store> loadStores(Collection<String> ids) {
        List<String> distinct = ids.stream().filter(Objects::nonNull).distinct().toList();
        if (distinct.isEmpty()) {
            return Map.of();
        }
        List<Store> stores = storeMapper.selectList(new LambdaQueryWrapper<Store>().in(Store::getId, distinct));
        Map<String, Store> map = new HashMap<>();
        for (Store s : stores) {
            map.put(s.getId(), s);
        }
        return map;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String str(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static long toLong(Object value) {
        if (value instanceof Number n) {
            return n.longValue();
        }
        return value == null ? 0 : Long.parseLong(String.valueOf(value));
    }

    private static String formatDate(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof java.time.LocalDate ld) {
            return TimeUtil.fmtDate(ld);
        }
        if (value instanceof java.sql.Date d) {
            return TimeUtil.fmtDate(d.toLocalDate());
        }
        if (value instanceof java.time.LocalDateTime ldt) {
            return TimeUtil.fmtDate(ldt.toLocalDate());
        }
        if (value instanceof java.sql.Timestamp ts) {
            return TimeUtil.fmtDate(ts.toLocalDateTime().toLocalDate());
        }
        String text = String.valueOf(value);
        return text.length() >= 10 ? text.substring(0, 10) : text;
    }

    private static String formatDateTime(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof java.time.LocalDateTime ldt) {
            return TimeUtil.fmt(ldt);
        }
        if (value instanceof java.sql.Timestamp ts) {
            return TimeUtil.fmt(ts.toLocalDateTime());
        }
        return String.valueOf(value);
    }

    private static int normalizePage(Integer page) {
        return page == null || page < 1 ? 1 : page;
    }

    private static int normalizePageSize(Integer pageSize) {
        if (pageSize == null || pageSize < 1) {
            return DEFAULT_PAGE_SIZE;
        }
        return Math.min(pageSize, MAX_PAGE_SIZE);
    }
}
