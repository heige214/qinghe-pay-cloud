package com.qinghe.paycloud.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.qinghe.paycloud.entity.StoreOrder;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

public interface StoreOrderMapper extends BaseMapper<StoreOrder> {

    String ORDER_COLUMNS =
            "id, tenant_id AS tenantId, store_id AS storeId, order_no AS orderNo, "
            + "trade_no AS tradeNo, channel_id AS channelId, shift_id AS shiftId, member_id AS memberId, "
            + "original_amount AS subtotal, discount_amount AS discount, paid_amount AS amount, "
            + "pay_method AS payMethod, status, cashier_id AS cashierId, created_at AS createdAt ";

    /**
     * 无登录上下文场景（支付宝回调 / 定时补偿）先按订单号定位所属租户，
     * 随后在 AuthContext.runWithTenant 内执行带租户条件的业务 SQL。
     */
    @InterceptorIgnore(tenantLine = "true")
    @Select("SELECT " + ORDER_COLUMNS + "FROM orders WHERE order_no = #{orderNo} LIMIT 1")
    StoreOrder selectByOrderNoGlobal(@Param("orderNo") String orderNo);

    @InterceptorIgnore(tenantLine = "true")
    @Select("SELECT " + ORDER_COLUMNS + "FROM orders WHERE pay_method = 'ALIPAY_QR' "
            + "AND status = 'PENDING' AND created_at < #{threshold} ORDER BY created_at ASC LIMIT 20")
    List<StoreOrder> selectPendingAlipayGlobal(@Param("threshold") LocalDateTime threshold);

    /**
     * 行锁读取订单，供后台退款并发控制使用（须在事务内调用）。
     * 注意：@Select 不走 MyBatis-Plus 的 @TableField 映射，须显式把列名 AS 成实体字段名。
     */
    @Select("SELECT " + ORDER_COLUMNS + "FROM orders WHERE id = #{id} FOR UPDATE")
    StoreOrder selectForUpdate(@Param("id") String id);

    /** 按订单ID只读查询所属门店，供 04 分账执行期按门店解析收益账户（租户由拦截器自动注入） */
    @Select("SELECT store_id FROM orders WHERE id = #{id} LIMIT 1")
    String selectStoreIdById(@Param("id") String id);
}
