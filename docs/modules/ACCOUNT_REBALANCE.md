# 账户调仓

成员 C · `feature/account-rebalance` · [开发日志](../development/logs/account-rebalance/)

## 需求与流程

投顾指定单户对比持仓、现金及目标权重，不要求持仓集合与标准组合一致。

锁定选定账户 → 加载配置和持仓 → 计算转换明细 → 空持仓用现金建仓，其他情况按单户调仓。无差额时不制单。

## 代码与接口

前端 `/account-rebalance` 由 Trading.vue 展示，GET /api/workspace 提供快照。后端模块路径相对 [模块根目录](../../backend/src/main/java/com/jinweilan/trade/modules/)。

account_rebalance 只有包说明。实际单户逻辑复用 portfolio_rebalance/Plans、Allocation 和 portfolio/Portfolios，修改前与 B 协调。

POST /api/plans，scope=ACCOUNT，subject 为账户编号，requestId 为 UUID。通过 Orders.create 制单。 详见[接口契约](../api/API_CONTRACT.md)。

## 当前进展

P1-06 已覆盖 102 独立调仓、103 建仓及驳回。个别账户限制待确认（I01）。 [验收记录](../testing/TEST_REPORT.md)

> 修改者签名：Pan　|　修改时间：2026-12-18 09:49:28 +08:00
