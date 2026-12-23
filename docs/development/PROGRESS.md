# 项目进度 · 2026-12-18

Phase 1 教学版已完成开发验证，需求规则待小组评审。当前本机 MySQL 常驻，应用通过 scripts 目录启动。首次演示见根目录 README。测试证据见 [验收记录](../testing/TEST_REPORT.md)。

|模块|状态|当前成果|剩余主要工作|最后更新|
|---|---|---|---|---|
|架构与身份|DONE|V2、双角色授权、JWT、隔离库|超出教学规模前评估会话管理|2026-12-18|
|组合调仓|DONE|匹配、预览及批量制单|核实阈值|2026-12-18|
|账户调仓|DONE|现金建仓与独立调整|核实限制|2026-12-18|
|交易单|DONE|分类、决策与操作历史|评审驳回粒度|2026-12-18|
|交割单|DONE|逐笔交割和成功入账|评审冲正|2026-12-18|
|差错处理|DONE|同类重发及结果追踪|评审多次重试|2026-12-18|
|规则评审|REVIEW|I01–I05 暂行方案|教师及组内确认|2026-12-18|

状态为 TODO、IN_PROGRESS、BLOCKED、REVIEW、DONE。当前只模拟金额转换，不支持真实交易。保留 Flyway 兼容提醒 I06。建议下一步先用 101 至 104 的用例核对课程要求。

> 修改者签名：Pan　|　修改时间：2026-12-18 09:46:17 +08:00

## 协作基线

沿用 Phase 1 教学版。A 负责交易单及集成，B 负责组合调仓，C 负责账户调仓，D 负责交割和差错。按[四条功能分支](COLLABORATION.md)维护，develop 联调，main 保留稳定版本。当前仅建立本地基线，远程共享尚未配置。

> 修改者签名：Pan　|　修改时间：2026-12-18 09:49:43 +08:00

## 管理端更新

完成双角色登录、组合环图、账户明细、交易与交割表格、差错重发入口、制单范围确认。保留成员 B 的四类筛选。见 [界面调整记录](logs/infrastructure/2026-12-21-console.md)。

> 修改者签名：Pan　|　修改时间：2026-12-21 08:40:24 +08:00

## 2026-12-21 账户调仓 Phase 2

成员 C 完成基础数据与查询服务（Funds、Accounts、Positions）、AccountQueries 只读门面及 AccountRebalances 单户制单骨架；`scope=ACCOUNT` 经 TradeController 进入骨架后继续复用 Plans/Allocation。后端编译与非数据库测试通过，前端类型检查与构建通过。新增隔离库用例因本机未配置 TEST_DB_URL 跳过，待复测；账户调仓状态 REVIEW。见 [Phase 2 日志](logs/account-rebalance/2026-12-21-phase2.md)。

> 修改者签名：hc　|　修改时间：2026-12-21 10:51:40 +08:00

## 2026-12-22 账户调仓并发回归

成员 C 完成同账户并发制单修复：`AccountRebalances.create` 先锁账户再建立读快照；`AccountRebalanceTest` 移除基金总数 6 的硬编码；新增 `AccountRebalanceConcurrencyTest` 4 项。隔离 MySQL 8.4.10 空库复测后端全量 15 项全部通过，并发用例单独连续 3 次通过；P2-C-01 由 REVIEW 更新为 DONE。P3 集成阻塞：`origin/develop` 尚未合入成员 A 的 `FundQueryService`，待合并后再接入并清理重复查询。见 [修复日志](logs/account-rebalance/2026-12-22-concurrency-fix.md)。

> 修改者签名：hc　|　修改时间：2026-12-22 18:50:47 +08:00

## Phase 2 基础数据与模块骨架 · 2026-12-21

按成员 A 的 Phase 2 开发提示词在 `feature/trade-order` 增量完成并自测；阶段整体为 `REVIEW`（实现和实际验证完成，等待负责人验收，不自动开始 Phase 3）。开发与自测完成后，经用户明确授权提交并推送至 `feature/trade-order`，未合并到 `develop` 或 `main`。

|工作项|状态|当前成果|证据/剩余|
|---|---|---|---|
|公共组件与精度规范|REVIEW|PageResult 分页、4xx 错误原因保留/绑定异常 400、UTC 会话时区、BigDecimal 口径|已记录 DECISIONS/DATABASE；需团队确认后生效于联调|
|基金基础数据（A 公共）|REVIEW|fund 扩展、FundQueryService、9 只教学基金含暂停申赎/停用；dev 可重复 upsert|真实库 5 项测试；A 归属待负责人/组内确认，规则值属教学模拟|
|交易单/明细迁移与骨架|REVIEW|V3 扩展+回填、V4 幂等索引、实体/Mapper/枚举/DTO/VO|test/dev/全新验收库迁移成功；旧历史样本回填未实测|
|交易单创建公共服务|REVIEW|校验、来源/基金、单事务、回滚、按账户幂等、并发保护；Phase 1 适配|35 项中相关服务/校验/回滚/并发/API 测试通过；不执行交易|
|交易单查询公共服务与页面|REVIEW|ID/编号/条件分页/详情；新列表与详情真实后端数据|后端+Chrome 最终 V4 构建验收通过；不包含新状态机动作|
|文档与阶段验收|REVIEW|独立日志、契约、架构/数据库/模块/决策/问题/测试报告同步|待负责人验收公共契约与 Phase 3 指令|

Phase 1 既有模块与规则评审状态保持上表；本次开发库迁移后交易业务表仍为零记录，验收写操作只在隔离库执行且已清理。详见 [Phase 2 独立日志](logs/trade-order/2026-12-21-phase-2-trade-order.md) 与 [测试报告](../testing/TEST_REPORT.md)。

> 修改者签名：潘宇涵（Pan，成员 A）　|　修改时间：2026-12-21 10:19:35 +08:00

## 审查修复进展 · 2026-12-22

按成员 A 交易单管理与集成修复指令完成 P1/P2 代码、迁移、测试、页面与文档；本修复整体状态 `REVIEW`（实现和隔离验收完成，待代码审查/PR 集成；B/C 合并联调待协调，不宣称三方已联调）。

|修复项|状态|结果/证据|
|---|---|---|
|P1 统一基金交易限制|REVIEW|FundTradeValidator 覆盖公共命令、旧 Orders（计划/账户/手动作业/差错）与执行前复核；真实隔离库验证 F07 正常买入后不可直接/账户调仓卖出，F08/F09/制单后状态变化/差错失败不误标/恢复后正常交易全部通过|
|P1 计划关联范围|REVIEW|V5 `rebalance_plan_account`；原计划 101/104 制单，102 原计划追加 409 无新增；同请求编号重试返回原两单，无孤立计划/范围；见 TradePlanScopeApiTest|
|P2 历史详情|REVIEW|V6 明细保存参考净值日期快照，旧历史 NULL 显示未知；公共与旧入口均保存；基金改为 3.0000/2026-12-21 后原单仍 2.3456/2026-12-18；列表/详情独立 rejection 且保留原备注，Chrome 双角色实际驳回/刷新通过|
|验证/文档|REVIEW|后端隔离 test 库 45/45 通过；前端构建通过；全新验收库 V1–V6 迁移成功并已清理；开发库备份后到 V6 且业务表 0；文档/日志 Pan 签名；B V3 编号冲突与 C 旧 Funds 接入记 ISSUES I16/I17|

详见 [审查修复日志](logs/trade-order/2026-12-22-review-fixes.md) 与 [测试报告](../testing/TEST_REPORT.md)。

> 修改者签名：Pan　|　修改时间：2026-12-22 18:49:32 +08:00

## Phase 3 调仓交易单创建与联调 · 2026-12-22

状态：**REVIEW（实现/自测/隔离模拟完成，待负责人审查与授权交付）**。A 工作区改动未提交/推送，PR #2 仍 open@be3d99e；不宣称 develop 已联调或阶段验收完成。

|范围|状态|成果/证据|
|---|---|---|
|A 单分支订单侧|REVIEW|TradeOrderAssembler 唯一装配规则，公共单笔/计划批次/旧 Orders 适配共用；新增原子 createPlanOrders；Plans.create 保留算法委托统一服务；归属/范围/历史指纹/终态追加保护补齐|
|A 后端/前端验证|DONE（自测）|官方 scripts/test-backend.ps1：51通过/0失败错误跳过；npm ci + npm run build通过；全新隔离库V1–V6+Chrome投顾真实UI提交计划→双角色列表/详情→基金更新后历史快照不变|
|A/B/C 隔离副本模拟|DONE（仅模拟）|B685bc97+C f8df1a3 合并临时副本，B V3→V7，59后端通过（含B手动作业真实测试、C并发4）、前端构建1687 modules通过；临时副本/验收库已清理，非develop联调|
|真实 develop/PR交付|BLOCKED/待授权|PR#2未合并；按指令未提交/推送/建PR/合并。T01/T03–T09 A有证据，T02仅模拟副本真实B路径通过；详见 Phase 3 日志|

> 修改者签名：Pan　|　修改时间：2026-12-22 19:38:48 +08:00

> 修改者签名：Pan　|　修改时间：2026-12-22 19:53:44 +08:00

## 账户调仓 P3 集成进展 · 2026-12-22

|项目|状态|结果/证据|
|---|---|---|
|P3 公共基金查询接入|DONE|已同步 `develop` `2c7062c`（合并提交 `c8b83a3`）；`Positions.list` 改用 `FundQueryService.listByCodes`，删除账户侧旧 `Fund`/`Funds`，`AccountRebalanceTest` 改按 F01/F02/F05 校验且不依赖基金数量；并发修复保持不变|
|验证/文档|DONE|隔离 MySQL 8.4 + V6 下后端 verify 51 项全部通过（0 失败/错误/跳过），含账户查询 2 项与并发 4 项；测试后隔离库待处理交易单 0；未重跑前端/浏览器/跨成员联合验收；模块文档、任务、问题、测试报告与 P3 日志已追加 hc 签名|

详见 [P3 日志](logs/account-rebalance/2026-12-22-fund-query-integration.md) 与 [测试报告](../testing/TEST_REPORT.md)。

> 修改者签名：hc　|　修改时间：2026-12-22 20:05:01 +08:00

> 修改者签名：Pan　|　修改时间：2026-12-22 20:05:09 +08:00

## PR #4 并发死锁修复 · 2026-12-22（待复审）

状态：**本地修复与自测完成，待负责人复审；PR #4 暂缓合并，提交/推送/合并另等授权**。审查版 `b0c7567` / develop `87b7d67`；保留 `stash@{0}` 的 Phase 4 WIP 和 D 逻辑不动，未启动新阶段。

|事项|结果|
|---|---|
|根因/修复|执行原订单→账户锁与制单账户→订单锁反向。`Decisions` 改为真实最外层 RC、无锁定位账户→账户行锁→订单 PENDING 锁定读复核；`Orders` 仅新增只读 `findAccountId`，其余不变|
|回归证据|新增死锁两方向各5共10项：原版 P-first 5失败/T-first 5通过，修复后10/10；新增决策并发3项通过；真实 HTTP 旧版 P409/T500，修复后两方向各5轮 T200 SUCCESS/P409正确原因、DB唯一成功终态、日志无死锁/锁超时/ERROR|
|全量验证|`scripts/test-backend.ps1` 最终70通过、0失败、0错误、0跳过，BUILD SUCCESS；隔离测试库 V6，验收库已清理、开发库未写入|
|Git|HEAD/origin仍 `b0c7567`，仅 Orders/Decisions两源码修改 + 两新测试 + 文档本地未提交；无前端/迁移改动；`stash@{0}` Phase4 WIP保留|

> 修改者签名：Pan　|　修改时间：2026-12-22 20:24:59 +08:00

> 修改者签名：Pan　|　修改时间：2026-12-22 20:32:07 +08:00

## 2026-12-23 账户调仓 Phase 3

|项目|状态|结果/证据|
|---|---|---|
|持仓对比与调仓预览|DONE（自测）|新增只读预览接口 `GET /api/account-rebalances/{account}/preview`，返回总资产、现金、目标配置对比、偏差、指令预览和校验问题；新增测试 5 项，隔离 MySQL 8.4.10 全量 75 项通过（0 失败/错误/跳过）|
|单户调仓页面|DONE（构建通过，页面待人工验收）|新增专用 `AccountRebalance.vue` 与路由，展示持仓对比、交易指令预览和账户调仓历史；确认仍通过 `POST /api/plans`（scope=ACCOUNT）生成 PENDING 交易单，不改实际持仓；`npm ci`、`npm run build` 通过|
|未验证/下一步|—|未执行浏览器人工页面回归与跨成员联合验收；待负责人安排页面验收/PR 审查，不自动推进 Phase 4|

详见 [Phase 3 日志](logs/account-rebalance/2026-12-23-phase3.md) 与 [测试报告](../testing/TEST_REPORT.md)。

> 修改者签名：hc　|　修改时间：2026-12-23 18:39:19 +08:00

## 2026-12-23 账户调仓 Phase 4

|项目|状态|结果/证据|
|---|---|---|
|交易单状态反馈|DONE（构建通过，页面待人工验收）|`AccountRebalance.vue` 在存在待处理交易单时每 5 秒自动刷新预览与历史，展示最近刷新时间和待处理提示；状态更新后自动恢复可制单状态，确认仍走 `POST /api/plans` 且不改持仓|
|交易单联调与持仓不变|DONE（自测，待 A Phase 4/5 合并后复测）|新增 `AccountRebalancePhase4IntegrationTest` 2 项，MockMvc 真实 HTTP 验证制单→状态查询→决策链路、制单不改持仓/现金、SUCCESS 只交割一次、驳回/失败释放账户且不改资产；隔离库全量 77 项通过，前端构建通过|
|未验证/下一步|—|A Phase 4/5 未合入 `develop`，其订单日志/新决策契约待合并后跨成员联调；未执行浏览器人工回归与容量压测|

详见 [Phase 4 日志](logs/account-rebalance/2026-12-23-phase4.md) 与 [测试报告](../testing/TEST_REPORT.md)。

> 修改者签名：hc　|　修改时间：2026-12-23 18:51:48 +08:00

## 2026-12-23 账户调仓 Phase 5

|项目|状态|结果/证据|
|---|---|---|
|唯一记账路径与重复回执验证|DONE（自测）|新增 `AccountRebalancePhase5PostingTest` 4 项：SUCCESS 单次记账、PARTIAL 仅成功明细记账、并发重复决策仅一胜且 409、重复交割回执行唯一约束拒绝；隔离库全量 81 项通过（0 失败/错误/跳过）；未改生产代码、迁移、共享契约和前端|
|跨分支记账路径验证|DONE（临时副本自测，待 A/D 合并后复测）|A `feature/trade-order@2a93b32` 临时快照复制本测试后，`Decisions → SettlementReceipts.ingest → Positions.transfer` 路径全量 126 项通过；A/D 尚未合入 `develop`，未合并分支|
|未验证/下一步|—|待 A/D 合入 `develop` 后按合并态复测；未执行浏览器人工页面回归与容量压测；不自动推进下一阶段|

详见 [Phase 5 日志](logs/account-rebalance/2026-12-23-phase5.md) 与 [测试报告](../testing/TEST_REPORT.md)。

> 修改者签名：hc　|　修改时间：2026-12-23 19:02:13 +08:00

## 2026-12-23 账户调仓 Phase 6

|项目|状态|结果/证据|
|---|---|---|
|回归测试与缺陷修复|DONE（自测）|修复 `AccountRebalancePreviewService` 的金额上限（单腿/交易单总金额）与 200 条明细校验，修正零资产/极小金额行状态；新增 `AccountRebalancePhase6Test` 6 项与 `AccountRebalancePreviewServiceUnitTest` 4 项，覆盖资金不足与持仓异常回滚重试、精度与尾差、基金限制、预览只读与权限|
|验证结果|通过|隔离 MySQL 8.4.10 全量 `verify` 91 项通过（0 失败/错误/跳过），测试后隔离库业务表计数均为 0；前端 `npm run build` 通过（未改前端源码）|
|未验证/下一步|—|A/D Phase 4/5 尚未合入 `develop`，跨成员合并态联调待其合并后复测；未执行浏览器人工回归与容量压测；不自动推进下一阶段|

详见 [Phase 6 日志](logs/account-rebalance/2026-12-23-phase6.md) 与 [测试报告](../testing/TEST_REPORT.md)。

> 修改者签名：hc　|　修改时间：2026-12-23 19:15:33 +08:00

## 2026-12-23 账户调仓 Phase 7

|项目|状态|结果/证据|
|---|---|---|
|页面完善与缺陷修复|DONE（自测）|`AccountRebalance.vue` 增加提示分组、加载/空态与窄屏样式；修复账户建仓单 `sourceType=OPEN` 被历史过滤导致历史为空、待处理提示为 0 的缺陷；只改前端两文件，未改迁移/接口/权限|
|验证结果|通过|隔离 MySQL 8.4.10 后端全量 `verify` 91 项通过（0 失败/错误/跳过），测试后隔离库业务表计数为 0；`npm run build` 通过；Edge headless/CDP 自动化 10 项全通过（1440×1000 与 390×844），截图已存 `docs/testing/evidence/`|
|未验证/下一步|—|A/D Phase 4/5 尚未合入 `develop`，合并态联调待其合入后复测；未做容量压测与正式人工验收；不自动推进下一阶段|
|文档与报告|DONE（自测）|模块文档、TASKS、PROGRESS、TEST_REPORT、ISSUES、Phase 7 日志与个人报告已追加 `hc` 签名；PR #7 待负责人审查|

详见 [Phase 7 日志](logs/account-rebalance/2026-12-23-phase7.md)、[测试报告](../testing/TEST_REPORT.md) 与 [个人报告](account-rebalance-personal-report.md)。

> 修改者签名：hc　|　修改时间：2026-12-23 19:28:00 +08:00
