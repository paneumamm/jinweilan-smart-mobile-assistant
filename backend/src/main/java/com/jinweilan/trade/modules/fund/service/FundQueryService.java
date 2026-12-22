package com.jinweilan.trade.modules.fund.service;

import com.jinweilan.trade.modules.fund.dto.FundQueryRequest;
import com.jinweilan.trade.modules.fund.vo.FundVO;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

/**
 * 基金基础数据只读服务，供 A 校验交易参数以及 B/C/D 查询使用。
 * 当前确认模型以基金代码 code 作为自然主键（即基金 ID），category 即基金类型。
 */
public interface FundQueryService {
    /** 按基金代码/ID 查询；不存在时抛出 404。 */
    FundVO getByCode(String fundCode);

    /** 批量查询，去重并按代码升序返回；不存在的代码不会出现在结果中，由调用方决定如何处理。 */
    List<FundVO> listByCodes(Collection<String> fundCodes);

    /** 按基金类型（category）查询。 */
    List<FundVO> listByType(String category);

    /** 查询全部有效基金（status=ACTIVE）。 */
    List<FundVO> listActive();

    /** 按净值日期查询。 */
    List<FundVO> listByNetValueDate(LocalDate netValueDate);

    /** 组合条件查询，所有条件为空时返回全部基金，按代码升序。 */
    List<FundVO> query(FundQueryRequest request);

    boolean isActive(String fundCode);

    boolean canSubscribe(String fundCode);

    boolean canRedeem(String fundCode);
}
