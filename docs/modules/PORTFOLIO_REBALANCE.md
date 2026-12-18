# 组合调仓

成员 B · `feature/portfolio-rebalance` · [开发日志](../development/logs/portfolio-rebalance/)

## 需求与流程

投顾按标准组合筛选持仓标的一致的账户，预览差额并批量生成交易单。

按账户编号锁定 → 比较正持仓与目标集合 → 计算转换明细 → 跳过已达标账户 → 同一计划按户制单。任一待处理冲突导致整批回滚。

## 代码与接口

前端 `/portfolio-rebalance` 由 Trading.vue 展示，GET /api/workspace 提供快照。后端模块路径相对 [模块根目录](../../backend/src/main/java/com/jinweilan/trade/modules/)。

portfolio_rebalance/Plans、Allocation，依赖 account/Accounts、portfolio/Portfolios 和 order/Orders。算法与 C 共用。

POST /api/plans，scope=PORTFOLIO，subject 为组合编号，requestId 为 UUID。返回交易单编号数组。 详见[接口契约](../api/API_CONTRACT.md)。

## 当前进展

P1-05 已验证组合 1 匹配 101、104，排除 102、103。阈值与尾差待评审（I01、I04）。 [验收记录](../testing/TEST_REPORT.md)

> 修改者签名：Pan　|　修改时间：2026-12-18 09:49:28 +08:00
