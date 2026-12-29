# 差错处理

成员 D · `feature/settlement-correction` · [开发日志](../development/logs/settlement-correction/)

## 需求与流程

投顾筛选失败交割，替换同类基金，保留原始失败结果并追踪新单。

校验失败交割与替代基金 → 锁定账户 → 检查后续调仓 → 生成 CORRECTION 待处理单 → 关联原交割 → 交交易员复核。

## 代码与接口

前端 `/correction` 自 Phase 2 起由 `views/Correction.vue` 展示，失败筛选、替代基金与重发历史查询走 GET /api/corrections 系列接口；此前共享 Trading.vue 的快照仍保留给其他路由。后端模块路径相对 [模块根目录](../../backend/src/main/java/com/jinweilan/trade/modules/)。

correction/Corrections、CorrectionQueries、CorrectionRepository、CorrectionController 依赖 account/Accounts、order/Orders、settlement/Settlements，读取基金类别、交割与原指令。

POST /api/corrections 传 settlement、target，返回新单号。correction_record 限制每笔失败交割仅重发一次。 详见[接口契约](../api/API_CONTRACT.md)。

## 当前进展

P1-08 已验证 104 的失败明细替换为 F06 后成功。再次失败的链路上限待确认（I02）。 [验收记录](../testing/TEST_REPORT.md)

## Phase 2 基础数据与查询（2026-12-21）

- 实体：`CorrectionRecord`（原交割单、新交易单、处理人）、`CorrectionStatus`（重发交易单状态映射）；查询视图 `CorrectionView`、`AlternativeFund`。
- 数据访问：`CorrectionRepository` 负责 correction_record 的写入、重发历史分页、失败交割分页（复用交割查询）及同类替代基金查询；`Corrections.resend` 的记录插入改走仓库，原有唯一性、同类、来源/目标校验与单次重发规则不变。
- 基础查询：`CorrectionQueries` + `CorrectionController` 提供 `GET /api/corrections`（重发历史）、`GET /api/corrections/failed`（失败交割，支持重发状态筛选）、`GET /api/corrections/{settlementId}`（重发详情）、`GET /api/corrections/{settlementId}/alternatives`（同类替代基金候选）。
- 页面骨架：`frontend/src/views/Correction.vue`，分“待处理失败交割”“重发历史”两个标签页；投顾可查看替代基金并沿用既有 `POST /api/corrections` 生成重发待处理单，交易员只读；保留原始失败记录。
- 数据：复用 V2 的 correction_record 与既有交割/交易单表，无新迁移。
- 验证：`ModuleQueryTest`、`QueryEndpointsTest` 与既有测试通过，详见 [Phase 2 日志](../development/logs/settlement-correction/2026-12-21-phase2.md)。
- 遗留：方案预览与确认的完整交互、再次失败链路与上限规则见 I02；异步回执/状态回报见 I03。

## Phase 3 联调测试数据（2026-12-21）

- 失败交割测试数据见 [Phase 3 测试数据](../testing/PHASE3_TEST_DATA.md)：903 部分成功产生 1 条待重发失败交割，905 全失败产生 2 条失败交割；通过 `GET /api/corrections/failed` 核对可查询性。
- 验证：`Phase3RebalanceContractTest` 8 项与隔离库全量 `mvn verify` 27 项全部通过，详见 [Phase 3 日志](../development/logs/settlement-correction/2026-12-21-phase3.md)。

> 修改者签名：lcy13　|　修改时间：2026-12-21 09:33:39 +08:00

## Phase 4–7 失败重发闭环与页面完善（2026-12-21）

- 闭环验证：在隔离 MySQL 的 `Phase4ReceiptContractTest` 中补充 `repeatedFailureKeepsHistoryAndCanBeCorrectedAgain`：原失败交割重发至同类替代基金后再次失败，新失败交割可继续生成下一层重发单并最终成功；原失败记录状态保持 FAIL，重发历史保留两条记录，原失败交割仍只能重发一次。
- 查询与页面：`Correction.vue` 保留“待处理失败交割”和“重发历史”双标签；投顾可查看替代基金并生成 CORRECTION 单，交易员只读；页面加入重置按钮、基金类别提示和再次失败说明，原有接口契约未变。
- 验证：全量 `mvn verify` 41 项通过（含差错重发闭环与再次失败链路），`npm run build` 通过；再次失败可继续形成新失败交割已由测试证明，但 I02 的全局重试上限与同类分类规则仍需确认。[Phase 5–7 日志](../development/logs/settlement-correction/2026-12-21-phase5-7.md)

> 修改者签名：lcy13　|　修改时间：2026-12-21 12:28:48 +08:00

## Phase 5 A/D 收口说明（2026-12-23，Pan 集成）

- 合并 D 的失败筛选/同类替代/重发/历史查询及页面；投顾可生成CORRECTION新单，交易员仍只读差错入口，POST corrections权限不变。真实HTTP：失败交割3(F05/F02/F01)，F05替代仅F06/混合；匿名401/trader403；advisor重发返回新单#2 CORRECTION PENDING2000；重复请求409；UNRETRIED由3→2、RETRIED=1；新单再次SUCCESS后原3失败保留且历史显示F05→F06/#1→#2/成功；现金10000→8000、新增F06持仓2000且无重复入账。`repeatedFailureKeeps...` 真实库回归覆盖再次失败可继续替换。未虚构全局重试上限/分类业务确认；详见 [A Phase5 日志](../development/logs/trade-order/2026-12-23-phase-5-trade-order.md)。

> 修改者签名：Pan　|　修改时间：2026-12-23 18:32:25 +08:00

### 交易单追踪与差错处理

替代匹配仅在同类候选内筛选，排除来源、原目标、不可申购、停用或净值不可用的基金，转换还需核对来源可赎回。先比较风险等级绝对差，再比较最近七个净值日中共同区间的涨跌幅平均绝对差。少于三个共同日期不计算走势差。须人工选择并确认。

> 修改者签名：Codex（受用户委托）　|　修改时间：2026-12-29 21:09:02 +08:00
