# 金微蓝 · 交易管理子系统

东北大学软件学院教学实训。Phase 1 已接通双角色登录、组合与单户调仓、交易员下单或驳回、模拟交割、差错重发及操作记录。只处理虚构账户。

## 快速启动（PowerShell）

在项目根目录使用 JDK 21、Node 24、npm 11、MySQL 8.x。已配置本机常驻库的用户直接执行下方命令，无需输入密码。其他机器先按 [环境指南](docs/development/ENVIRONMENT.md) 建库并设置连接变量。Maven Wrapper 首次运行需要网络。

```powershell
.\scripts\check-env.ps1
.\scripts\start-backend.ps1
```

第二个终端在根目录运行

```powershell
.\scripts\start-frontend.ps1
```

打开 [工作台](http://127.0.0.1:5173/)、[健康检查](http://127.0.0.1:8080/api/health)、[Swagger UI](http://127.0.0.1:8080/swagger-ui/index.html)。首页应显示可访问、已连接。Ctrl+C 分别停止前后端，MySQL 保持运行。已配置本机加密凭据时，可另开终端运行 ` .\scripts\mysql.ps1 ` 进入数据库。

参见 [详细环境](docs/development/ENVIRONMENT.md)、[协作指南](AGENTS.md)、[Phase 0 报告](docs/development/logs/2026-12-18-project-initialization.md)、[验收清单](docs/testing/TEST_REPORT.md)、[下一步](docs/development/TASKS.md)。

## 本机快速登录

使用项目默认启动脚本后，打开 [投顾登录](http://127.0.0.1:5173/login/advisor) 输入 tg 或 [交易员登录](http://127.0.0.1:5173/login/trader) 输入 jy，两者测试密码均为 123456。开发页自动填入，可直接点击登录系统。教学数据持久化，建议用两个标签页分别测试。简化账号限本机，勿将端口转发到公网。禁用方式见 [环境指南](docs/development/ENVIRONMENT.md)。

## Phase 1 演示

启动后在本机单独打开 PowerShell 执行 `.\scripts\show-demo.ps1` 查看随机教学密码。请勿截图或提交密码。账户 advisor 为投顾，trader 为交易员。打开两个浏览器标签分别登录，切换到另一标签后点刷新。页面刷新会清除登录令牌。

1. 使用投顾进入组合调仓，查看四户匹配和金额预览，生成计划。初始数据中 101 和 104 匹配。
2. 交易员进入交易单管理，选“首笔成功，其余失败”，对 104 模拟下单。查看逐笔交割。
3. 投顾进入差错处理，选择另一只混合类基金并重发。交易员选择全部成功并处理新单。投顾刷新追踪结果。
4. 账户调仓可选择 103 体验现金建仓。操作会持久化，第二次演示应按当前持仓选择账户。

[初始设计](docs/architecture/PHASE1_DESIGN.md) · [接口说明](docs/api/API_CONTRACT.md) · [阶段记录](docs/development/logs/2026-12-18-phase1.md)。本机全套后端测试运行 `.\scripts\test-backend.ps1`。

> 修改者签名：Pan　|　修改时间：2026-12-18 09:45:31 +08:00

## 团队开发

查看 [分工及分支操作](docs/development/COLLABORATION.md)、[模块索引](docs/architecture/MODULES.md) 和 [当前任务](docs/development/TASKS.md)。四条功能分支汇入 develop，main 保存稳定版本。各模块设计位于 docs/modules，阶段记录按模块存入 docs/development/logs。

> 修改者签名：Pan　|　修改时间：2026-12-18 09:49:43 +08:00

> 修改者签名：Pan　|　修改时间：2026-12-21 08:40:24 +08:00

## Phase 2 基础能力（2026-12-21）

交易单管理已补齐基础数据与公共服务：基金基础数据只读服务（风险等级、模拟净值/日期、有效与申赎状态、可重复的 dev 教学目录）、`POST/GET /api/orders` 与 `GET /api/orders/{id}`、`TradeOrderCommandService`/`TradeOrderQueryService`、数据库 V3/V4。`/trade-order` 现在展示真实后端分页列表（编号、来源、账户、组合、金额、状态、时间），支持编号/来源/账户/状态/创建时间筛选与重置，详情页展示逐笔基金、方向、申请金额/参考份额估算和既有操作记录；交易员可见的“一键下单/驳回”仍沿用 Phase 1 模拟入口，完整状态机留 Phase 4。原组合/账户调仓、交割、差错与其他页面不变。

启动仍使用 `.\scripts\start-backend.ps1` 与 `.\scripts\start-frontend.ps1`；隔离后端测试为 `.\scripts\test-backend.ps1`。开发前请先备份；已有开发库启动时由 Flyway 自动增量到 V4，仅 dev 且非 prod 的教学目录 upsert 不会进入生产。接口契约见 [API_CONTRACT.md](docs/api/API_CONTRACT.md)，本阶段记录见 [Phase 2 日志](docs/development/logs/trade-order/2026-12-21-phase-2-trade-order.md)。

> 修改者签名：潘宇涵（Pan，成员 A）　|　修改时间：2026-12-21 10:12:34 +08:00

## 交易单审查修复（2026-12-22）

交易单管理按审查意见补齐：所有直接制单、组合/账户调仓、差错重发及交易员执行前复核共用基金有效/可申购/可赎回限制；组合计划用 `rebalance_plan_account` 固定创建时账户范围，原计划不能给范围外账户追加订单；明细保存参考净值日期快照，基金后续改净值/日期不回写历史，旧历史无日期显示“未知”；列表和详情独立展示交易员驳回原因原文并保留原备注。数据库由 Flyway 自动增量到 V6。说明与验证见 [审查修复日志](docs/development/logs/trade-order/2026-12-22-review-fixes.md)、[接口契约](docs/api/API_CONTRACT.md)、[测试报告](docs/testing/TEST_REPORT.md)。B 手动作业迁移编号与 C 旧基金查询接入需按日志/台账协调后再合并联调。

> 修改者签名：Pan　|　修改时间：2026-12-22 18:49:32 +08:00

## 已使用手动调仓 V3 的本地库

若历史版本 3 是 `V3__manual_portfolio_plan.sql`，请备份后使用 `.\scripts\start-backend.ps1 -LegacyPortfolioV3`，后续启动该库也需带此参数。新库及交易单 V3 库沿用原命令。详见[数据库迁移说明](docs/architecture/DATABASE.md)。

> 修改者签名：Pan　|　修改时间：2026-12-22 19:57:59 +08:00

## Phase 3 调仓交易单统一创建（2026-12-22，本地待审查）

交易单模块新增 `TradeOrderAssembler` 统一装配规则与受限 Java `TradeOrderCommandService.createPlanOrders`：组合/账户计划完成选户后由订单服务原子落库计划、实际账户范围、整批 PENDING 订单主表/明细与 CREATE 日志；计划/范围/订单共同提交回滚、同 requestId 重放返回原单、终态也不可换键追加，历史无指纹订单兼容。`Plans.create` 保留原响应/算法并委托统一服务；旧 `Orders.create/createCorrection` 兼容 B 手动作业/D 差错。列表、详情、API 字段与既有权限不变，历史净值日期快照/驳回原因继续有效。A 单分支隔离测试51项、合并 B/C 的临时副本59项/前端构建通过，投顾从页面提交组合计划后双角色刷新验收通过。按指令改动仅在本地 `feature/trade-order` 工作区待审查，未提交/推送/创建PR；真实develop联调、B迁移重编号/C FundQueryService接入仍待协调，详见 [Phase 3 日志](docs/development/logs/trade-order/2026-12-22-phase-3-trade-order.md)。

> 修改者签名：Pan　|　修改时间：2026-12-22 19:38:48 +08:00

> 修改者签名：Pan　|　修改时间：2026-12-22 20:33:21 +08:00

## Phase 4 交易单下单、驳回与状态管理（2026-12-22，本地自测待审查）

新增统一 `OrderStatePolicy`、完善决策参数/回执校验与逐笔/汇总原子落账，新增服务端按订单分页的 `GET /api/orders/{id}/logs`，列表/详情复用交易员决策组件并保留投顾只读。交易员可确认模拟下单或填写原因整单驳回；SUCCESS/FAIL/PARTIAL/REJECTED 终态不可重复操作，超时/校验/事务异常保持 PENDING、资产与终态日志全回滚；并发/驳回竞争仅一个胜者。A 集成分支官方 verify 88项通过、npm ci/build通过、两独立Chrome会话T12验收通过；临时模拟D合并122项121通过（唯一失败为D旧文案契约），D真实合入仍待协调。Phase4改动未提交/推送/合并，详见 [Phase 4 日志](docs/development/logs/trade-order/2026-12-22-phase-4-trade-order.md)。

> 修改者签名：Pan　|　修改时间：2026-12-22 21:02:14 +08:00

## Phase 5 交割单与差错处理集成（2026-12-23，本地自测待审查）

在 `feature/trade-order` 本地集成交割/差错模块：真实HTTP决策现由A统一入口委托D SettlementReceipts唯一入账，直接回执也统一先账户后订单锁；失败筛选/同类替代/重发/历史页面可用。隔离后端122项全通过、前端npm ci/build1698模块、真实HTTP失败→重发成功闭环及投顾Chrome交割/差错页面验收通过。未提交/推送/合develop，业务未确认重试上限/异步/冲正等仍保留；详见 [Phase 5日志](docs/development/logs/trade-order/2026-12-23-phase-5-trade-order.md)。

> 修改者签名：Pan　|　修改时间：2026-12-23 18:32:25 +08:00
