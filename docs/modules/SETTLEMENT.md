# 交割单管理

成员 D · `feature/settlement-correction` · [开发日志](../development/logs/settlement-correction/)

## 需求与流程

按账户和交易类型查看逐笔执行金额与失败原因，成功明细只入账一次。

锁定待处理单 → 教学网关返回明细 → 写交割 → 成功笔调用 Positions.transfer → 汇总订单终态。失败笔不划转。

## 代码与接口

前端 `/settlement` 由 Trading.vue 展示，GET /api/workspace 提供快照。后端模块路径相对 [模块根目录](../../backend/src/main/java/com/jinweilan/trade/modules/)。

settlement/Decisions、position/Positions，依赖 order/Orders 以及 integration/trading 下的 TradingGateway。

交易员 POST /api/orders/{id}/decision 触发，读取 items 的 settlement_id、outcome、executed、reason。settlement 的 item_id 和 execution_id 分别唯一。 详见[接口契约](../api/API_CONTRACT.md)。

## 当前进展

P1-07 已验证部分成功及重复决策。冲正和异步回报未实现（I03）。 [验收记录](../testing/TEST_REPORT.md)

> 修改者签名：Pan　|　修改时间：2026-12-18 09:49:28 +08:00
