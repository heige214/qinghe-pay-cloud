package com.qinghe.paycloud.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.qinghe.paycloud.entity.Account;
import org.apache.ibatis.annotations.Mapper;

/** 账户数据访问（04 账户与分账模块新增）。 */
@Mapper
public interface AccountMapper extends BaseMapper<Account> {
}
