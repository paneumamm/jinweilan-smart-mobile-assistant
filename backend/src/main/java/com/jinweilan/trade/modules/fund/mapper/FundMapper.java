package com.jinweilan.trade.modules.fund.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.jinweilan.trade.modules.fund.entity.Fund;
import org.apache.ibatis.annotations.Mapper;

/** 基金基础数据访问。由 MyBatis-Plus 通用 Mapper 提供参数化查询。 */
@Mapper
public interface FundMapper extends BaseMapper<Fund> {
}
