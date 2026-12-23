# 交割单管理

成员 D · `feature/settlement-correction` · [开发日志](../development/logs/settlement-correction/)

## 需求与流程

按账户和交易类型查看逐笔执行金额与失败原因，成功明细只入账一次。

锁定待处理单 → 教学网关返回明细 → 写交割 → 成功笔调用 Positions.transfer → 汇总订单终态。失败笔不划转。

## 代码与接口

前端 `/settlement` 自 Phase 2 起由 `views/Settlement.vue` 展示，GET /api/settlements 与详情接口提供分页查询；此前共享 Trading.vue 的只读快照仍保留给其他路由。后端模块路径相对 [模块根目录](../../backend/src/main/java/com/jinweilan/trade/modules/)。

settlement/Decisions、Settlements、SettlementRepository、SettlementController，position/Positions，依赖 order/Orders 以及 integration/trading 下的 TradingGateway。

交易员 POST /api/orders/{id}/decision 触发，读取 items 的 settlement_id、outcome、executed、reason。settlement 的 item_id 和 execution_id 分别唯一。 详见[接口契约](../api/API_CONTRACT.md)。

## 当前进展

P1-07 已验证部分成功及重复决策。冲正和异步回报未实现（I03）。 [验收记录](../testing/TEST_REPORT.md)

## Phase 2 基础数据与查询（2026-12-21）

- 实体：`Settlement`（交割单行）、`SettlementOutcome`（SUCCESS/FAIL）；查询视图 `SettlementView`、筛选条件 `SettlementFilter`。
- 数据访问：`SettlementRepository` 统一 settlement 表的写入与只读查询；`Decisions.decide` 中的 settlement 插入改走仓库，事务、逐笔入账和唯一键约束保持原样。
- 基础查询：`Settlements` 提供分页列表与详情；`SettlementController` 暴露 `GET /api/settlements`（按账户、结果、指令类型、基金代码、基金类别筛选）与 `GET /api/settlements/{id}`。
- 页面骨架：`frontend/src/views/Settlement.vue`，支持账户/结果/类型/基金代码筛选、分页列表、失败原因与重发信息展示、详情弹窗。
- 数据：复用 V2 的 settlement、trade_item、trade_order、correction_record，无新迁移。
- 验证：`ModuleQueryTest` 9 项通过；`QueryEndpointsTest` 1 项（真实 MySQL 隔离库 + MockMvc）通过；其余既有测试通过，详见 [Phase 2 日志](../development/logs/settlement-correction/2026-12-21-phase2.md)。
- 遗留：日期范围筛选、失败原因筛选与导出待后续阶段确认；重试上限、冲正与异步回报分别见 I02、I03。

## Phase 3 联调测试数据（2026-12-21）

- 隔离测试夹具与模拟回执约定见 [Phase 3 测试数据](../testing/PHASE3_TEST_DATA.md)：覆盖建仓尾差、组合调仓筛选、部分成功、全部失败及交割查询联动。
- 验证：`Phase3RebalanceContractTest` 8 项通过；隔离库执行 `mvn verify` 共 27 项全部通过，详见 [Phase 3 日志](../development/logs/settlement-correction/2026-12-21-phase3.md)。

> 修改者签名：lcy13　|　修改时间：2026-12-21 09:33:39 +08:00

## Phase 4–7 回执适配与查询完善（2026-12-21）

- 回执适配：新增 `SettlementReceipts` 与 `SettlementItem`；`Decisions.decide` 先经 `TradingGateway` 查询并接收模拟回执，再交由 `SettlementReceipts` 统一完成校验、幂等重放、执行号去重、明细入账、持仓划转和订单状态汇总。支持同批一致执行号合并、缺项整批回滚、同执行号金额/结果/失败原因冲突 409、终态订单返回“已处理”且不重复入账。
- 查询与页面：`Settlement.vue` 新增基金类别筛选与重置按钮，修正类别输入提示；`GET /api/settlements` 分页、详情、失败原因与重发信息联调通过。
- 验证：`SettlementReceiptsTest` 8 项通过；`Phase4ReceiptContractTest` 6 项（真实隔离 MySQL）通过；全量 `mvn verify` 41 项通过（0 失败、0 错误、0 跳过）；`npm run build` 通过。未验证异步回执、冲正（I03）以及完整浏览器人工回归；日期范围与导出仍保留为后续确认项。[Phase 4 日志](../development/logs/settlement-correction/2026-12-21-phase4.md)

> 修改者签名：lcy13　|　修改时间：2026-12-21 12:28:48 +08:00

## Phase 5 A/D 收口说明（2026-12-23，Pan 集成）

- 本分支已并入 D 5ff13e2 的 SettlementReceipts/查询/页面；`Decisions→SettlementReceipts.ingest` 是 HTTP 唯一回执入账路径，D 负责幂等重放、执行号/明细冲突、交割写入、逐笔明细状态、成功腿 Positions.transfer 和主单汇总；A 保留状态/入参/锁序网关前校验与 Orders.finish 审计。
- `SettlementReceipts.ingest` 直接调用入口也改为先 `Orders.findAccountId`、再 `Accounts.lock`、再 `Orders.lockForResult`，避免直接回执与制单出现订单→账户反向等待。
- 真实HTTP/Chrome验证：103建仓FAIL生成3笔失败；/api/settlements筛选、详情、重发信息、投顾/交易员权限、重发成功后的新成功交割F062000与原3失败全部正确；最终122项后端通过。未验证业务未确认的重试上限/分类规则、异步/冲正/真实网关。记录见 [A Phase5 日志](../development/logs/trade-order/2026-12-23-phase-5-trade-order.md)。

> 修改者签名：Pan　|　修改时间：2026-12-23 18:32:25 +08:00
