package com.qinghe.paycloud.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.qinghe.paycloud.entity.SysApprovalGroupMember;
import org.apache.ibatis.annotations.Mapper;

/** 审批组成员数据访问（12 组织与系统模块新增）。 */
@Mapper
public interface SysApprovalGroupMemberMapper extends BaseMapper<SysApprovalGroupMember> {
}
