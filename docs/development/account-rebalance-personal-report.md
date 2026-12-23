# 账户调仓个人报告（成员 C · hc）

- 项目：金微蓝教学交易管理（禁止接入真实交易系统或导入真实凭据与账户）
- 分工：成员 C，账户调仓
- 工作分支：`feature/account-rebalance`
- 说明：本文件为按本人实际分工留存的过程证据与工程底稿；正式课程报告另行编写。

## 1. 职责范围

账户调仓面向特定财富账户，允许持仓集合与标准组合不一致。本人负责单户调仓链路的设计、实现与回归：基础数据查询、账户持仓与目标配置对比、只读调仓预览、资金与份额校验、指定账户调仓制单入口、前端账户调仓页面及测试证据。单户计划与转换计算复用公共 `portfolio_rebalance/Plans`、`Allocation` 与 `portfolio/Portfolios`，基金元数据通过 `FundQueryService` 获取，交易单创建与执行状态通过公共交易单服务完成，不跨模块直接访问 Mapper。

## 2. 主要工作过程与证据

| 阶段 | 本人完成内容 | 关键文件/提交 | 验证证据 |
|---|---|---|---|
| Phase 2 | 账户/持仓查询与基础数据整理，账户调仓只读门面与制单骨架 | `account_rebalance/AccountQueries.java`、`AccountRebalances.java`、`account/Account.java`、`position/Position.java`、`Positions.list`、`AccountRebalanceTest` | 阶段日志 [Phase 2](logs/account-rebalance/2026-12-21-phase2.md)，隔离库测试（首阶段 15 项通过） |
| P3 集成 | 接入公共 `FundQueryService`，删除账户侧重复基金查询，`Positions.list` 缺元数据显式冲突 | `Positions.java`、`AccountRebalanceTest.java` | [P3 集成日志](logs/account-rebalance/2026-12-22-fund-query-integration.md)，后端 51 项通过 |
| Phase 3 | 持仓对比预览接口与专用账户调仓页面，预览返回偏差、转换指令、待处理状态与不可执行原因 | `AccountRebalancePreview`、`AccountRebalancePreviewService`、`AccountRebalanceController`、`AccountRebalance.vue`、`api/account-rebalance.ts` | [Phase 3 日志](logs/account-rebalance/2026-12-23-phase3.md)，75 项通过、前端构建通过 |
| Phase 4 | 交易单创建/状态反馈联调测试，页面在有待处理单时每 5 秒自动刷新并同步解除制单禁用 | `AccountRebalancePhase4IntegrationTest`、`AccountRebalance.vue` 轮询逻辑 | [Phase 4 日志](logs/account-rebalance/2026-12-23-phase4.md)，77 项通过 |
| Phase 5 | 唯一记账契约下持仓更新回归：成功单只记账一次、PARTIAL 仅成功明细入账、重复/并发决策 409 不重复改资产、重复回执行被唯一约束拒绝 | `AccountRebalancePhase5PostingTest` | [Phase 5 日志](logs/account-rebalance/2026-12-23-phase5.md) 与 A 临时快照复测，126 项通过 |
| Phase 6 | 修复预览与确认口径不一致：单腿金额、交易单总金额与 200 条明细上限校验，修正零资产/极小金额行状态 | `AccountRebalancePreviewService`、`AccountRebalancePhase6Test`、`AccountRebalancePreviewServiceUnitTest` | [Phase 6 日志](logs/account-rebalance/2026-12-23-phase6.md)，后端 91 项通过 |
| Phase 7 | 页面提示分组、加载/空态、窄屏样式；修复建仓 OPEN 单历史不显示与待处理提示为 0 的缺陷；补充设计文档、测试证据和个人报告 | `AccountRebalance.vue`、`api/account-rebalance.ts` 及本阶段文档、截图 | [Phase 7 日志](logs/account-rebalance/2026-12-23-phase7.md)，后端 91 项、前端构建、浏览器自动化 10 项通过 |

## 3. 关键设计与决策

1. **复用公共能力**：单户调仓只负责账户范围的行为、查询与校验入口，不重新实现组合权重、交易单或记账逻辑；依赖公共 `Plans`、`TradeOrderCommandService`、`FundQueryService`、`FundTradeValidator` 等接口，避免跨模块访问 Mapper。
2. **预览只读、确认幂等**：`GET /api/account-rebalances/{account}/preview` 只计算偏差、转换明细与校验问题，不修改现金或持仓；确认仍调用既有 `POST /api/plans`（`scope=ACCOUNT`，`requestId` 为 UUID），同一请求重放不重复制单；计划创建本身不改变实际持仓。
3. **预览与制单同口径**：在预览层补齐与 `TradeOrderAssembler` 一致的金额上限、明细条数及参考净值相关校验，并修正目标权重非零但实际金额为 0 时误判为 `BALANCED` 的问题，避免出现页面显示可执行但仍被制单层拒绝的情况。
4. **历史查询缺陷修复**：账户建仓 OPEN 单的公共 `source_type` 是 `OPEN`，原历史查询按 `ACCOUNT_REBALANCE` 过滤会漏掉新建仓单。修复为按 `accountId` 查询既有订单接口，由页面区分历史（`ACCOUNT_REBALANCE`/`OPEN`）与待处理计数（全部 `PENDING`），不改公共接口契约。
5. **窄屏与可访问性**：页面增加 `aria-busy`、提示区 `aria-live`、加载/无账户空态及窄屏布局，保证页面不横向溢出、关键操作按钮可触达、待处理状态对投顾/交易员角色呈现一致。

## 4. 验证证据

- 后端隔离 MySQL 8.4.10（Flyway V6）全量 Maven `verify`：**91 项测试通过，0 失败、0 错误、0 跳过**；测试后隔离库业务表计数均为 0。
- 前端 `npm run build`：退出 0，`vue-tsc --noEmit` 无错，Vite 7.3.2 构建成功。
- 浏览器自动化（Edge headless + CDP，基于构建产物与隔离库后端）：**10/10 项通过**，覆盖投顾/交易员角色、账户 103 预览与确认制单、待处理提示与历史入口、390×844 窄屏布局、无控制台/网络错误。
- 截图证据：[桌面 1440×1000](../testing/evidence/account-rebalance-phase7-desktop.png)、[窄屏 390](../testing/evidence/account-rebalance-phase7-mobile.png)；详细测试记录见 [测试报告](../testing/TEST_REPORT.md)。
- 后端全量日志、构建日志与浏览器 JSON 报告位于本机忽略目录 `.local`（`verify-phase7.log`、`build-phase7.log`、`p7-browser-report.json`）。

## 5. 问题、经验与待验证事项

- 回归中发现的 `sourceType` 过滤缺陷说明前端过滤条件必须与后端的来源类型定义一致；仅靠接口联调而不验证真实页面，会漏掉页面显示层的缺陷。
- 测试中 JSON 小数反序列化会丢失 `BigDecimal` 的 `scale`，涉及精度断言时直接断言服务层返回值，避免误报。
- 资金不足、持仓变化等异常通过事务回滚保持订单 PENDING 与持仓/现金不变；持仓更新必须经公共唯一记账入口，不在 C 侧绕过。
- **尚未验证**：A Phase 4/5 与 D 的记账契约尚未合入 `develop`，跨成员合并态联调、容量压测和负责人正式人工验收尚未完成；本报告中的结果均为当前分支自测与浏览器自动化证据，不代表最终验收通过。

## 6. 参考资料与入口

- 模块说明：[账户调仓](../modules/ACCOUNT_REBALANCE.md)
- 协作分工：[COLLABORATION.md](COLLABORATION.md)
- 阶段日志：[account-rebalance 日志目录](logs/account-rebalance/)
- 需求基线：[REQUIREMENTS.md](../requirements/REQUIREMENTS.md)

> 修改者签名：hc　|　修改时间：2026-12-23 19:28:00 +08:00
