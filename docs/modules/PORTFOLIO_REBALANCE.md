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

## 页面完善 · 组合概览与账户筛选

组合调仓页面新增独立的概览组件，展示账户快照中的标准组合成分、基金代码及目标权重，并汇总全部、待调整、已达标、不匹配账户数量。点击对应状态卡片筛选账户列表，切换组合后恢复全部账户。筛选仅改变显示范围，批量制单仍面向所选组合内符合条件且存在差额的全部账户。当前组合没有账户快照时，页面显示目标权重暂不可用的提示。

组件位于 [PortfolioOverview.vue](../../frontend/src/views/portfolio/PortfolioOverview.vue)，由共享页面 [Trading.vue](../../frontend/src/views/Trading.vue) 在组合调仓路由下调用。继续使用既有 GET /api/workspace 和 POST /api/plans，金额明细仍由后端计算。目标权重编辑、基金增删及组合独立详情接口待需求与契约评审。

本次前端构建与浏览器只读验证通过，详细结果见[开发日志](../development/logs/portfolio-rebalance/2026-12-18-overview.md)。

> 修改者签名：selectance（成员 B）　|　修改时间：2026-12-18 10:50:23 +08:00
