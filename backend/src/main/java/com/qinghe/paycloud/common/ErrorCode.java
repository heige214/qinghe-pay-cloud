package com.qinghe.paycloud.common;

/**
 * 业务错误码（沿用 openapi.yaml 约定分段）。
 */
public final class ErrorCode {

    private ErrorCode() {
    }

    public static final int SUCCESS = 0;
    /** 参数/校验错误 */
    public static final int BAD_REQUEST = 10001;
    /** 未登录 / 令牌失效 */
    public static final int UNAUTHORIZED = 20001;
    /** 无该功能权限 / 端不匹配 */
    public static final int NO_PERMISSION = 20002;
    /** 无该功能权限 / 端不匹配 */
    public static final int FORBIDDEN = 20003;
    /** 端不匹配（X-Portal 与角色集不符） */
    public static final int PORTAL_MISMATCH = 20003;
    /** 超出数据范围 / 跨租户 */
    public static final int OUT_OF_SCOPE = 20004;
    /** 账号或密码错误 */
    public static final int LOGIN_FAILED = 20010;
    /** 账号已停用 */
    public static final int ACCOUNT_DISABLED = 20011;
    /** 手机号已存在 */
    public static final int PHONE_EXISTS = 30001;
    /** 资源不存在（渠道/订单/账户/规则/分账/结算/转账 ID 查无） */
    public static final int NOT_FOUND = 10002;
    /** 系统内部错误 */
    public static final int SERVER_ERROR = 50000;
}
