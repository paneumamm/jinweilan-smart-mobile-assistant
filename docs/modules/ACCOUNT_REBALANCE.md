# 账户调仓

成员 C · `feature/account-rebalance` · [开发日志](../development/logs/account-rebalance/)

## 需求与流程

投顾指定单户对比持仓、现金及目标权重，不要求持仓集合与标准组合一致。

锁定选定账户 → 加载配置和持仓 → 计算转换明细 → 空持仓用现金建仓，其他情况按单户调仓。无差额时不制单。

## 代码与接口

前端 `/account-rebalance` 由 Trading.vue 展示，GET /api/workspace 提供快照。后端模块路径相对 [模块根目录](../../backend/src/main/java/com/jinweilan/trade/modules/)。

account_rebalance 现有 AccountQueries（只读查询门面）和 AccountRebalances（单户制单入口）；实际单户计划与转换计算继续复用 portfolio_rebalance/Plans、Allocation 和 portfolio/Portfolios，修改前与 B 协调。基金、账户、持仓基础数据分别由 fund/Funds、account/Accounts、position/Positions 的服务提供。

POST /api/plans，scope=ACCOUNT，subject 为账户编号，requestId 为 UUID。通过 Orders.create 制单。 详见[接口契约](../api/API_CONTRACT.md)。

## 当前进展

P1-06 已覆盖 102 独立调仓、103 建仓及驳回。个别账户限制待确认（I01）。 [验收记录](../testing/TEST_REPORT.md)

> 修改者签名：Pan　|　修改时间：2026-12-18 09:49:28 +08:00

### Phase 2 基础数据与查询骨架

新增 `Fund`/`Funds.list()`、`Account`、`Position`，并扩展 `Accounts.list()/find(int)`、`Positions.list(int account)`；`AccountQueries` 提供 `accounts()`、`account(id)`、`holdings(account)`、`snapshot(account)` 只读查询；`AccountRebalances.create(account, requestId, actor)` 校验账户后委托 `Plans.create("ACCOUNT", ...)`，`TradeController` 的 ACCOUNT 范围改走该入口，接口契约与 PORTFOLIO 范围不变。新增 `AccountRebalanceTest` 2 项，依赖 `TEST_DB_URL` 隔离库。详见 [Phase 2 日志](../development/logs/account-rebalance/2026-12-21-phase2.md)。

状态 REVIEW：代码已完成，后端编译及非数据库测试通过，新增隔离库用例与页面验证待复测。

> 修改者签名：hc　|　修改时间：2026-12-21 10:51:40 +08:00

### 2026-12-22 并发回归与测试适配

`AccountRebalances.create` 调整为先用 `accounts.lock("ACCOUNT", account)` 取得账户行锁，再执行 `accounts.find(account)`，避免可重复读快照在等待锁前建立而导致待处理单漏判；制单仍委托 `Plans.create`。`AccountRebalanceTest` 改为按 F01/F02/F05 编码校验基金名称与分类，不再依赖基金总数 6。新增 `AccountRebalanceConcurrencyTest` 4 项与 `cleanup-test.sql`，覆盖同账户不同请求并发、相同请求幂等、独立账户不阻塞、缺失账户与待处理冲突。隔离 MySQL 8.4.10 空库 V1–V2 下后端 verify 15 项全部通过（含新增并发用例），并发用例单独连续 3 次通过；P2-C-01 隔离库复测完成，状态更新 DONE。`origin/develop` 尚未合入 `FundQueryService`，P3 集成待 A 合并后按任务执行。详见 [日志](../development/logs/account-rebalance/2026-12-22-concurrency-fix.md)。

> 修改者签名：hc　|　修改时间：2026-12-22 18:50:47 +08:00

### 2026-12-22 接入公共基金查询服务（P3）

`feature/account-rebalance` 已同步 `develop` `2c7062c`（合并提交 `c8b83a3`）。`Positions.list(int account)` 现只从持仓表读取编码与数量，通过 `FundQueryService.listByCodes` 获取基金名称与分类，基金元数据缺失时显式冲突；`AccountRebalanceTest` 改按 F01/F02/F05 编码校验存在与属性，不再依赖基金总数；删除账户侧旧 `Fund`/`Funds` 重复查询，未跨模块访问 Mapper，未改接口、迁移和前端。隔离 MySQL 8.4 下后端 verify 51 项全部通过（含 `AccountRebalanceTest` 2 项与 `AccountRebalanceConcurrencyTest` 4 项），测试后隔离库待处理交易单为 0；P3-C-01 状态 DONE，I17 账户侧接入完成待合入。详见 [P3 日志](../development/logs/account-rebalance/2026-12-22-fund-query-integration.md)。

> 修改者签名：hc　|　修改时间：2026-12-22 20:05:01 +08:00

### 2026-12-23 Phase 3 持仓对比、预览与单户调仓页面

新增 `AccountRebalancePreview`、`AccountRebalancePreviewService` 和 `AccountRebalanceController`，提供 `GET /api/account-rebalances/{account}/preview`：只读对比账户实际持仓与目标权重，返回总资产、现金、偏差、状态、基金转换指令预览、待处理交易单和不可执行原因；校验复用 `FundQueryService`、`FundTradeValidator`，覆盖权重合计、基金缺失/净值无效、现金及持仓不足、金额精度、参考份额和基金申赎限制。预览不修改持仓和现金；确认仍走 `POST /api/plans`（scope=ACCOUNT），由 `AccountRebalances → Plans → 公共交易单服务` 生成 PENDING 指令。前端新增 `src/api/account-rebalance.ts` 和 `src/views/account/AccountRebalance.vue`，`/account-rebalance` 改为专用页面，展示对比、指令预览与账户调仓历史；`Trading.vue` 旧分支保留但不经该路由访问。新增 `AccountRebalancePreviewTest` 5 项；隔离 MySQL 8.4.10 全量 `verify` 75 项通过（0 失败/错误/跳过），前端 `npm ci` 与 `npm run build` 通过。未执行浏览器人工回归和跨成员联调，详见 [Phase 3 日志](../development/logs/account-rebalance/2026-12-23-phase3.md)。

> 修改者签名：hc　|　修改时间：2026-12-23 18:39:19 +08:00

### 2026-12-23 Phase 4 交易单创建联调与状态反馈

账户调仓页面在存在待处理交易单时每 5 秒自动刷新预览与账户调仓历史，并展示最近刷新时间；状态更新后自动解除待处理提示和制单禁用。确认仍通过 `POST /api/plans`（scope=ACCOUNT）并保持 `requestId` 幂等，不改实际持仓和现金。新增 `AccountRebalancePhase4IntegrationTest` 2 项，通过真实 MockMvc HTTP 串联制单、交易单列表状态查询和交易员决策：验证制单不改持仓/现金、待处理单阻止重复制单并在预览给出原因、SUCCESS 后只交割一次且历史状态同步为 SUCCESS、重复决策返回 409；验证驳回和执行失败不改持仓并释放账户可重新制单。隔离 MySQL 8.4.10 全量 77 项通过，前端 `npm run build` 通过，测试后隔离库清理。A 的 Phase 4/5（如订单日志接口和新决策契约）尚未合入 `develop`，本次基于当前分支已合入的 A Phase 3 交易单/决策契约验证；未执行浏览器人工回归，跨成员完整联调待 A 合并后复测。详见 [Phase 4 日志](../development/logs/account-rebalance/2026-12-23-phase4.md)。

> 修改者签名：hc　|　修改时间：2026-12-23 18:51:48 +08:00

### 2026-12-23 Phase 5 唯一记账契约下的持仓更新验证

新增 `AccountRebalancePhase5PostingTest` 4 项，覆盖成功决策只交割一次且重复决策 409 不改资产、PARTIAL 仅成功明细入账且重放 409、并发重复决策仅一胜且 409、重复交割回执行由 `settlement(execution_id,item_id)` 唯一约束拒绝。当前分支隔离库全量 81 项通过（0 失败/错误/跳过）；未改生产代码、迁移、共享接口与前端。另将本测试复制到 A 推送的 `feature/trade-order@2a93b32` 临时快照（`Decisions → SettlementReceipts.ingest → Positions.transfer` 记账路径）验证，全量 126 项通过；A/D 分支尚未合入 `develop`，该结果仅为临时副本联调自测，待合并后复测。`Positions.transfer` 自身不做幂等，C 侧不绕过统一记账入口直接调用。详见 [Phase 5 日志](../development/logs/account-rebalance/2026-12-23-phase5.md)。

> 修改者签名：hc　|　修改时间：2026-12-23 19:02:13 +08:00

### 2026-12-23 Phase 6 账户调仓回归测试与缺陷修复

修复预览与确认口径不一致的问题：`AccountRebalancePreviewService` 增加单腿金额、交易单总金额与 200 条明细上限校验（与 `TradeOrderAssembler` 一致），并修正行状态判断，目标权重非零但实际为 0（含零资产或金额舍入为 0）显示 `MISSING`，目标权重为 0 且实际为 0 显示 `BALANCED`。新增 `AccountRebalancePhase6Test` 6 项（无差异/零资产、资金不足与持仓异常事务回滚及重试、精度与尾差、基金限制与金额上限、预览只读与权限）及 `AccountRebalancePreviewServiceUnitTest` 4 项（基金/净值异常、现金/持仓不足、金额与份额精度、明细条数上限）。隔离 MySQL 8.4.10 全量 `verify` 91 项通过（0 失败/错误/跳过），前端 `npm run build` 通过；未改迁移、接口契约和前端源码。A/D Phase 4/5 尚未合入 `develop`，未执行浏览器人工回归与跨成员合并态联调。详见 [Phase 6 日志](../development/logs/account-rebalance/2026-12-23-phase6.md)。

> 修改者签名：hc　|　修改时间：2026-12-23 19:15:33 +08:00

### 2026-12-23 Phase 7 页面完善、测试证据与个人报告

现行实现说明（对上文早期描述的更新）：`/account-rebalance` 路由使用专用 `frontend/src/views/account/AccountRebalance.vue`；持仓元数据由 `FundQueryService` 提供，账户对比预览由 `GET /api/account-rebalances/{account}/preview` 提供，`Trading.vue` 中旧账户分支不再经该路由访问。账户调仓历史通过既有 `GET /api/orders?accountId=...` 拉取后，在页面筛选 `sourceType` 为 `ACCOUNT_REBALANCE` 或 `OPEN`（单户建仓 OPEN 单的公共来源类型为 `OPEN`）；待处理计数仍统计该账户全部 `PENDING` 订单以对齐后端限制。修复此前后端按 `sourceType=ACCOUNT_REBALANCE` 查询导致建仓后历史为空及待处理提示为 0 的缺陷；未改后端接口、数据库迁移或权限规则。

页面增加 `aria-busy`、提示区分组（`aria-live`）、加载/无账户空态与窄屏响应式样式；保持待处理订单每 5 秒自动刷新、预览只读及确认走 `POST /api/plans`（scope=ACCOUNT、requestId 幂等）。验证：隔离 MySQL 8.4.10 后端全量 `verify` 91 项通过；`npm run build` 通过；Edge headless/CDP 自动化在 1440×1000 与 390×844 下 10 项检查全部通过（无页面横向溢出、两列指标、工具区纵向、确认按钮满宽、角色权限、无控制台/网络错误），证据见 [测试报告](../testing/TEST_REPORT.md) 与 [桌面截图](../testing/evidence/account-rebalance-phase7-desktop.png)、[窄屏截图](../testing/evidence/account-rebalance-phase7-mobile.png)。未验证：A/D Phase 4/5 合入 `develop` 后的合并态联调、容量压测与正式人工验收。设计文档、测试证据与个人报告见 [Phase 7 日志](../development/logs/account-rebalance/2026-12-23-phase7.md)、[个人报告](../development/account-rebalance-personal-report.md)。

> 修改者签名：hc　|　修改时间：2026-12-23 19:28:00 +08:00


## 2026-12-24 自定义账户调仓

投顾可在账户调仓页面切换“恢复标准组合”和“自定义账户调仓”。自定义模式默认载入标准组合权重，允许添加基金池内基金、移除基金及填写百分比权重（均大于 0，合计恰为 100%，最多 8 位百分比小数）。编辑后须重新预览：实际持仓/目标对比、预计交易、限制及待处理订单检查共用标准预览逻辑。确认时在账户锁内再次计算预览指纹；若发生变化则拒绝并提示重新预览。交易单由既有统一接口服务原子创建，仍须交易员执行并经交割入账，失败仍走现有差错流程。交易员可查看账户持仓和历史但不能编辑或提交自定义方案。

自定义目标仅作用于本次计划，不修改客户关联的标准组合、不改其他账户、不直接写持仓；历史展示当次目标权重。后续仍可选择恢复标准组合，客户是否偏离标准的原有语义不变。沿用基金池状态、申购及赎回限制，不新增客户级基金限制规则。

> 修改者签名：Codex（受用户委托）　|　修改时间：2026-12-24 12:11:40 +08:00

### 账户健康诊断

教学评分只展示所选目标与实际持仓的差异。配置匹配度占 40 分，偏离度为含现金的各项权重差绝对值之和的一半。资产分散度占 20 分，按已投资部分单只最高权重超出目标最高权重的部分扣减。风险匹配度占 25 分，按已投资部分 R1 至 R5 加权等级差绝对值除以 4 扣减。资金利用率占 15 分，按现金占比扣减。总分四舍五入。缺风险等级、空账户、未建仓或目标无效时不打总分。仅使用预览和基金池数据，不参与制单或风险承受能力判断。

> 修改者签名：Codex（受用户委托）　|　修改时间：2026-12-29 20:44:48 +08:00
