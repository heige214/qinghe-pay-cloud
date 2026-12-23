package com.qinghe.paycloud.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.qinghe.paycloud.entity.StoreOrder;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

public interface StoreOrderMapper extends BaseMapper<StoreOrder> {

    /**
     * 行锁读取订单，供后台退款并发控制使用（须在事务内调用）。
     * 注意：@Select 不走 MyBatis-Plus 的 @TableField 映射，须显式把列名 AS 成实体字段名。
     */
    @Select("SELECT id, tenant_id AS tenantId, store_id AS storeId, order_no AS orderNo, "
            + "shift_id AS shiftId, member_id AS memberId, "
            + "original_amount AS subtotal, discount_amount AS discount, paid_amount AS amount, "
            + "pay_method AS payMethod, status, cashier_id AS cashierId, created_at AS createdAt "
            + "FROM orders WHERE id = #{id} FOR UPDATE")
    StoreOrder selectForUpdate(@Param("id") String id);

    /** 按订单ID只读查询所属门店，供 04 分账执行期按门店解析收益账户（租户由拦截器自动注入） */
    @Select("SELECT store_id FROM orders WHERE id = #{id} LIMIT 1")
    String selectStoreIdById(@Param("id") String id);
}
