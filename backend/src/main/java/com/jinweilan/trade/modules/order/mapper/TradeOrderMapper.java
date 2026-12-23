package com.jinweilan.trade.modules.order.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.jinweilan.trade.modules.order.entity.TradeOrder;
import java.util.List;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface TradeOrderMapper extends BaseMapper<TradeOrder> {
    /** 以财富账户行锁串行化同一账户的创建、幂等判断与待处理冲突检查。 */
    @Select("SELECT id FROM wealth_account WHERE id = #{accountId} FOR UPDATE")
    Integer lockAccount(@Param("accountId") int accountId);

    @Select("SELECT * FROM trade_order WHERE idempotency_key = #{key} AND account_id = #{accountId} FOR UPDATE")
    TradeOrder findByIdempotencyKey(@Param("key") String key, @Param("accountId") int accountId);

    @Select("SELECT COUNT(*) FROM trade_order WHERE account_id = #{accountId} AND status = 'PENDING'")
    int countPendingByAccount(@Param("accountId") int accountId);

    /** 锁定读最新待处理单；即使外层为可重复读，也在取得账户锁之后读取最新已提交状态。 */
    @Select("SELECT id FROM trade_order WHERE account_id = #{accountId} AND status = 'PENDING' ORDER BY id FOR UPDATE")
    List<Long> lockPendingOrderIds(@Param("accountId") int accountId);

    @Select("SELECT portfolio_id FROM wealth_account WHERE id = #{accountId}")
    Integer findAccountPortfolio(@Param("accountId") int accountId);

    @Select("SELECT scope FROM rebalance_plan WHERE id = #{planId}")
    String findPlanScope(@Param("planId") String planId);

    @Select("SELECT id FROM rebalance_plan WHERE id = #{planId} FOR UPDATE")
    String lockPlan(@Param("planId") String planId);

    @Select("SELECT subject_id FROM rebalance_plan WHERE id = #{planId}")
    Integer findPlanSubject(@Param("planId") String planId);

    @Select("SELECT advisor FROM rebalance_plan WHERE id = #{planId}")
    String findPlanAdvisor(@Param("planId") String planId);

    @Insert("INSERT INTO rebalance_plan(id,scope,subject_id,advisor) VALUES (#{planId},#{scope},#{subjectId},#{actor})")
    int insertPlan(@Param("planId") String planId, @Param("scope") String scope,
                   @Param("subjectId") int subjectId, @Param("actor") String actor);

    @Select("SELECT * FROM trade_order WHERE plan_id = #{planId} ORDER BY id")
    List<TradeOrder> findByPlanId(@Param("planId") String planId);

    @Insert("INSERT INTO rebalance_plan_account(plan_id,account_id) VALUES (#{planId},#{accountId})")
    int registerPlanAccount(@Param("planId") String planId, @Param("accountId") int accountId);

    @Select("SELECT COUNT(*) FROM rebalance_plan_account WHERE plan_id = #{planId} AND account_id = #{accountId}")
    int countPlanAccounts(@Param("planId") String planId, @Param("accountId") int accountId);

    @Select("SELECT COUNT(*) FROM trade_order WHERE plan_id = #{planId} AND account_id = #{accountId}")
    int countPlanOrders(@Param("planId") String planId, @Param("accountId") int accountId);

    @Select("SELECT outcome FROM settlement WHERE id = #{settlementId}")
    String findSettlementOutcome(@Param("settlementId") long settlementId);

    @Select("SELECT COUNT(*) FROM correction_record WHERE settlement_id = #{settlementId}")
    int countCorrectionsBySettlement(@Param("settlementId") long settlementId);
}
