package com.qinghe.paycloud.web;

import com.qinghe.paycloud.auth.AuthContext;
import com.qinghe.paycloud.auth.RequirePermission;
import com.qinghe.paycloud.common.BizException;
import com.qinghe.paycloud.common.ErrorCode;
import com.qinghe.paycloud.common.Result;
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
import com.qinghe.paycloud.service.AdminStoreTerminalService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 管理后台 · 07 门店与终端（只读） */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminStoreTerminalController {

    private final AdminStoreTerminalService adminStoreTerminalService;

    public AdminStoreTerminalController(AdminStoreTerminalService adminStoreTerminalService) {
        this.adminStoreTerminalService = adminStoreTerminalService;
    }

    @GetMapping("/stores")
    @RequirePermission("store:info:list")
    public Result<PageVo<StoreItemVo>> stores(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer pageSize) {
        requireAdminPortal();
        return Result.ok(adminStoreTerminalService.listStores(keyword, status, page, pageSize));
    }

    @GetMapping("/stores/{id}")
    @RequirePermission("store:info:list")
    public Result<StoreDetailVo> storeDetail(@PathVariable String id) {
        requireAdminPortal();
        return Result.ok(adminStoreTerminalService.storeDetail(id));
    }

    @GetMapping("/stores/{id}/members")
    @RequirePermission("org:store:member:view")
    public Result<PageVo<StoreMemberVo>> storeMembers(
            @PathVariable String id,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer pageSize) {
        requireAdminPortal();
        return Result.ok(adminStoreTerminalService.listStoreMembers(id, page, pageSize));
    }

    @GetMapping("/devices")
    @RequirePermission("device:view")
    public Result<PageVo<DeviceItemVo>> devices(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String storeId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer pageSize) {
        requireAdminPortal();
        return Result.ok(adminStoreTerminalService.listDevices(keyword, storeId, status, type, page, pageSize));
    }

    @GetMapping("/devices/{id}/events")
    @RequirePermission("device:view")
    public Result<List<TerminalEventVo>> deviceEvents(@PathVariable String id) {
        requireAdminPortal();
        return Result.ok(adminStoreTerminalService.deviceEvents(id));
    }

    // ---------------- 门店写接口 ----------------

    @PostMapping("/stores")
    @RequirePermission("store:info:edit")
    public Result<StoreDetailVo> createStore(@RequestBody StoreSaveReq req) {
        requireAdminPortal();
        return Result.ok(adminStoreTerminalService.createStore(req));
    }

    @PutMapping("/stores/{id}")
    @RequirePermission("store:info:edit")
    public Result<StoreDetailVo> updateStore(@PathVariable String id, @RequestBody StoreSaveReq req) {
        requireAdminPortal();
        return Result.ok(adminStoreTerminalService.updateStore(id, req));
    }

    @DeleteMapping("/stores/{id}")
    @RequirePermission("store:info:edit")
    public Result<Void> deleteStore(@PathVariable String id) {
        requireAdminPortal();
        adminStoreTerminalService.deleteStore(id);
        return Result.ok();
    }

    // ---------------- 门店成员写接口 ----------------

    @PostMapping("/stores/{id}/members")
    @RequirePermission("org:store:member:edit")
    public Result<StoreMemberVo> createStoreMember(@PathVariable String id,
                                                   @RequestBody StoreMemberCreateReq req) {
        requireAdminPortal();
        return Result.ok(adminStoreTerminalService.createStoreMember(id, req));
    }

    @PatchMapping("/stores/{storeId}/members/{userId}")
    @RequirePermission("org:store:member:edit")
    public Result<StoreMemberVo> updateStoreMember(@PathVariable String storeId,
                                                   @PathVariable String userId,
                                                   @RequestBody StoreMemberUpdateReq req) {
        requireAdminPortal();
        return Result.ok(adminStoreTerminalService.updateStoreMember(storeId, userId, req));
    }

    @DeleteMapping("/stores/{storeId}/members/{userId}")
    @RequirePermission("org:store:member:edit")
    public Result<Void> deleteStoreMember(@PathVariable String storeId, @PathVariable String userId) {
        requireAdminPortal();
        adminStoreTerminalService.deleteStoreMember(storeId, userId);
        return Result.ok();
    }

    // ---------------- 终端设备写接口 ----------------

    @PostMapping("/devices")
    @RequirePermission("device:info:update")
    public Result<DeviceItemVo> createDevice(@RequestBody DeviceSaveReq req) {
        requireAdminPortal();
        return Result.ok(adminStoreTerminalService.createDevice(req));
    }

    @PutMapping("/devices/{id}")
    @RequirePermission("device:info:update")
    public Result<DeviceItemVo> updateDevice(@PathVariable String id, @RequestBody DeviceSaveReq req) {
        requireAdminPortal();
        return Result.ok(adminStoreTerminalService.updateDevice(id, req));
    }

    @DeleteMapping("/devices/{id}")
    @RequirePermission("device:info:update")
    public Result<Void> deleteDevice(@PathVariable String id) {
        requireAdminPortal();
        adminStoreTerminalService.deleteDevice(id);
        return Result.ok();
    }

    @PatchMapping("/devices/{id}/status")
    @RequirePermission("device:info:update")
    public Result<DeviceItemVo> updateDeviceStatus(@PathVariable String id, @RequestBody DeviceStatusReq req) {
        requireAdminPortal();
        return Result.ok(adminStoreTerminalService.updateDeviceStatus(id, req));
    }

    /** 门店端角色同样持有 device:view，管理后台只读接口仅允许 ADMIN 端访问 */
    private static void requireAdminPortal() {
        if (!"ADMIN".equals(AuthContext.require().getPortal())) {
            throw new BizException(ErrorCode.PORTAL_MISMATCH, "仅管理后台可访问");
        }
    }
}
