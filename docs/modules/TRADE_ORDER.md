# 交易单管理

成员 A · `feature/trade-order` · [开发日志](../development/logs/trade-order/)

## 需求与流程

统一创建建仓、调仓及差错单，交易员按账户和类型查看、下单或填写驳回原因。

计划或差错服务调用 Orders.create → PENDING → 交易员决策 → 成功、失败、部分成功或驳回。模拟超时保持待处理。

## 代码与接口

前端 `/trade-order` 由 Trading.vue 展示，GET /api/workspace 提供快照。后端模块路径相对 [模块根目录](../../backend/src/main/java/com/jinweilan/trade/modules/)。

order/Orders、order/Leg、audit/Audit；与 D 共同核对 settlement/Decisions 的锁和终态更新。

POST /api/orders/{id}/decision，传 scenario 或 rejection。依赖 trade_order、trade_item、operation_log。 详见[接口契约](../api/API_CONTRACT.md)。

## 当前进展

P1-04 已验证重复提交仅交割一次。待评审驳回粒度（I03）。 [验收记录](../testing/TEST_REPORT.md)

> 修改者签名：Pan　|　修改时间：2026-12-18 09:49:28 +08:00
