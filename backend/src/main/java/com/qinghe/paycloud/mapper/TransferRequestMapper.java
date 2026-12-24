package com.qinghe.paycloud.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.qinghe.paycloud.entity.TransferRequest;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** TransferRequest 数据访问（06 转账付款模块新增）。 */
@Mapper
public interface TransferRequestMapper extends BaseMapper<TransferRequest> {

    /**
     * 行锁查询（F5 审批 / F9 出账并发安全），必须在 @Transactional 内调用。
     * 注意：@Select 不走 @TableField 映射，必须显式列别名（04 踩坑）。
     */
    @Select("SELECT id, tenant_id AS tenantId, request_no AS requestNo, payee_name AS payeeName, "
            + "payee_account AS payeeAccount, biz_type AS bizType, amount, purpose, "
            + "from_account_id AS fromAccountId, creator_id AS creatorId, current_level AS currentLevel, "
            + "max_level AS maxLevel, status, receipt_no AS receiptNo, paid_at AS paidAt, created_at AS createdAt "
            + "FROM transfer_requests WHERE id = #{id} AND tenant_id = #{tenantId} FOR UPDATE")
    TransferRequest selectForUpdate(@Param("id") String id, @Param("tenantId") String tenantId);
}
