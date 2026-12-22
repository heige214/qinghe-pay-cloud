package com.qinghe.paycloud.dto;

import java.util.List;

/**
 * 管理后台 · 07 门店与终端 DTO（只读接口，独立于 StoreDtos）。
 * 金额单位均为分；时间字符串统一 yyyy-MM-dd HH:mm:ss，日期 yyyy-MM-dd。
 */
public final class AdminStoreTerminalDtos {

    private AdminStoreTerminalDtos() {
    }

    /** 通用分页返回 */
    public record PageVo<T>(List<T> list, long total, int page, int pageSize) {
    }

    /** 门店列表项 */
    public record StoreItemVo(
            String id,
            String code,
            String name,
            String type,
            String address,
            String regionId,
            String status,
            String soldOutDate,
            long todayAmount,
            String createdAt
    ) {
    }

    /** 门店详情：门店字段 + 订单记录数 / 成员数 / 设备数 */
    public record StoreDetailVo(
            String id,
            String code,
            String name,
            String type,
            String address,
            String regionId,
            String status,
            String soldOutDate,
            long todayAmount,
            String createdAt,
            long orderCount,
            long memberCount,
            long deviceCount
    ) {
    }

    /** 门店成员项（store_members + sys_user） */
    public record StoreMemberVo(
            String userId,
            String userName,
            String realName,
            String phone,
            String inStoreRole,
            int status,
            String createdAt
    ) {
    }

    /** 终端设备列表项（terminals + stores.name）；type 保留原码（POS/QRCODE/TABLET/PRINTER）由前端映射 */
    public record DeviceItemVo(
            String id,
            String storeId,
            String storeName,
            String name,
            String type,
            String code,
            String status,
            String lastHeartbeatAt,
            String createdAt
    ) {
    }

    /** 设备事件项（terminal_events） */
    public record TerminalEventVo(
            String id,
            String eventType,
            String level,
            String detail,
            String createdAt
    ) {
    }

    /** 门店新增/编辑请求（status 创建缺省 OPEN，编辑为空则不变） */
    public record StoreSaveReq(
            String code,
            String name,
            String type,
            String address,
            String regionId,
            String status
    ) {
    }

    /** 新增门店成员请求（登录账号=手机号，初始密码 123456） */
    public record StoreMemberCreateReq(
            String realName,
            String phone,
            String inStoreRole
    ) {
    }

    /** 编辑门店成员请求（角色 / 启用状态，均选填） */
    public record StoreMemberUpdateReq(
            String inStoreRole,
            Integer status
    ) {
    }

    /** 终端设备新增/编辑请求 */
    public record DeviceSaveReq(
            String storeId,
            String name,
            String type,
            String code,
            String status
    ) {
    }

    /** 终端设备状态变更请求（ONLINE / OFFLINE / DISABLED） */
    public record DeviceStatusReq(
            String status
    ) {
    }
}
