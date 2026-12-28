# 数据设计

MySQL 8.x / InnoDB / utf8mb4。V1 仅落地 sys_user、sys_role、sys_user_role，多对多关联用联合主键和外键。用户名及角色编码唯一，用户仅存密码哈希。V2 已实现下列概念关系。计划范围用 scope 和 subject_id 表达多态引用，操作人存用户名快照。

```mermaid
erDiagram
 User ||--o{ UserRole : has
 Role ||--o{ UserRole : grants
 User ||--o{ OperationLog : acts
 Portfolio ||--o{ PortfolioComponent : targets
 Fund ||--o{ PortfolioComponent : included
 Account ||--o{ Position : owns
 Fund ||--o{ Position : held
 Portfolio ||--o{ RebalancePlan : benchmark
 Account o|--o{ RebalancePlan : specific
 RebalancePlan o|--o{ TradeOrder : generates
 Account ||--o{ TradeOrder : trades
 TradeOrder ||--|{ TradeOrderItem : instructs
 Fund ||--o{ TradeOrderItem : subject
 TradeOrderItem ||--o{ Settlement : executes
 Settlement ||--o{ CorrectionRecord : failed
 Fund ||--o{ CorrectionRecord : substitute
 CorrectionRecord o|--o{ TradeOrder : retries
```

## V2 实现

|表|关键列与约束|
|---|---|
|fund、portfolio、portfolio_component|基金 code，分类 category，组合及基金联合主键，weight DECIMAL(12,10)|
|wealth_account、holding|账户关联标准组合，cash 及正持仓 amount 按元计，持仓以账户和基金为联合主键|
|rebalance_plan|UUID 主键即幂等键，scope 区分组合与单户，subject_id 为对应编号，advisor 留痕|
|trade_order、trade_item|每计划每户唯一；差错单无计划。明细含来源、目标和金额，空来源为现金|
|settlement|execution_id、item_id 分别唯一，记录 outcome、executed 和 reason|
|correction_record|settlement_id 主键，new_order_id 唯一，关联重发投顾|
|operation_log|订单、操作人、动作及时间|

表列 snake_case，交易主键 BIGINT，账户和组合 INT，时间 TIMESTAMP(6)。金额 DECIMAL(20,2)，Java BigDecimal。教学接口使用 JSON 数字，前端只格式化。大额和超出 JS 安全范围的 ID 上线前需改为字符串。当前无净值及份额模型。持仓允许余额为零，快照忽略零余额。方案按制单时数据生成，保留指令明细，历史权重与持仓的独立版本尚未实现。

只在 backend/src/main/resources/db/migration 新增 V数字__描述.sql。先备份，验证空库与升级，已应用迁移不可改，禁用 clean。V2 不带种子，dev 下 DemoData 在账号及基金为空且提供两个演示密码时才加载 demo.sql。

> 修改者签名：Pan　|　修改时间：2026-12-18 09:45:31 +08:00

## 手动调仓快照

V3__manual_portfolio_plan.sql 新建 manual_portfolio_plan，以 plan_id 为主键引用 rebalance_plan，保存 preview_hash 和两份 JSON 配置 previous_weights、target_weights。确认事务中同步替换所选组合的 portfolio_component。

> 修改者签名：Codex（成员 B 辅助开发）　|　修改时间：2026-12-22 12:21:05 +08:00

## Phase 2 增量迁移（2026-12-21）

已执行的 `V1__identity.sql`、`V2__trade.sql` 保持原样；新增 `V3__phase2_trade_order_foundation.sql`、`V4__phase2_order_idempotency_index.sql`。开发库迁移前已备份到被忽略的 `.local/pre-phase2-v3.sql`；`flyway clean` 仍禁用。

### 基金 `fund` 扩展

沿用 `code VARCHAR(16)` 自然主键（即业务 ID，不另建 id）及 `name/category`（category 为基金类型）。新增列与约束：

|列|类型/默认|约束/说明|
|---|---|---|
|risk_level|VARCHAR(8) DEFAULT 'R3'|R1–R5|
|net_value|DECIMAL(12,4) DEFAULT 1.0000|模拟单位净值，>0|
|net_value_date|DATE NULL|模拟净值日期|
|subscription_status / redemption_status|VARCHAR(16) DEFAULT 'OPEN'|OPEN/SUSPENDED/CLOSED|
|status|VARCHAR(16) DEFAULT 'ACTIVE'|ACTIVE/INACTIVE|
|created_at / updated_at|TIMESTAMP(6)|默认当前时间；updated_at ON UPDATE|

空库不插入业务种子。`demo.sql` 供 dev 空库首次教学初始化；`fund-catalog.sql` 可重复 upsert 9 只教学基金，仅 dev 且非 prod 的 `DemoData` 加载，不进入 Flyway，不自动写生产。F01–F06 为既有权益/固收/混合及不同净值；F07 指数暂停赎回、F08 货币暂停申购、F09 另类停用且申赎关闭。迁移对既有行给出安全默认值，实际教学库的净值等由 dev upsert 更新。

### 交易单主表 `trade_order` 扩展

保留 V2 的 `id/account_id/plan_id/kind/status/rejection/created_at`，新增：

|列|类型/约束|口径|
|---|---|---|
|order_no|VARCHAR(32) NOT NULL，唯一|新单 `TO-yyyyMMdd-12位大写十六进制`；旧单回填 `LEGACY-{id}`|
|portfolio_id|INT NOT NULL，FK portfolio(id)|创建时从账户归属组合取快照，校验可选请求值一致|
|source_type|VARCHAR(32) NOT NULL，CHECK|OPEN/PORTFOLIO_REBALANCE/ACCOUNT_REBALANCE/CORRECTION|
|source_id|VARCHAR(64) NOT NULL，非唯一|计划单为 rebalance_plan UUID；差错单为失败 settlement id；建仓为调用方业务引用|
|total_amount|DECIMAL(20,2) NOT NULL CHECK ≥0|等于所有有效明细 `amount` 之和；转换只计一次、不重复计转出转入|
|created_by|VARCHAR(64) NOT NULL|操作人用户名快照；HTTP 仅取 JWT Principal|
|remark|VARCHAR(200) NULL|备注，去除首尾空白；空串归一为 NULL|
|updated_at|TIMESTAMP(6) ON UPDATE|状态/字段更新自动刷新；旧单按日志最大时间回填|
|idempotency_key|VARCHAR(64) NOT NULL|按账户作用域唯一，见下|
|idempotency_hash|CHAR(64) NULL|新公共服务的规范化请求 SHA-256；旧适配层可空|

索引/约束：`uk_trade_order_no(order_no)`；V3 原建 `uk_trade_order_idempotency(idempotency_key, account_id)`，V4 并发验证后改为 `(account_id, idempotency_key)` 以避免同键不同账户插入时的间隙锁死锁。另有 `idx_trade_order_source(source_type,source_id)`、`idx_trade_order_account_status(account_id,status)`、`idx_trade_order_created(created_at,id)`；`kind`、`status`、`source_type` 与 `total_amount` 有 CHECK；既有 `UNIQUE(plan_id,account_id)`、账户外键与 `fk_trade_order_portfolio` 保留。幂等作用域是账户而非全局：同一计划 UUID/幂等键可生成多账户单，但同一账户同键只允许一单。

### 交易单明细 `trade_item` 扩展（实体 TradeOrderItem）

实际表名沿用 Phase 1 `trade_item`（Prompt 中的 `trade_order_item` 仅为建议命名），不重命名、不复制第二套明细。

|列|类型/约束|口径|
|---|---|---|
|trade_direction|VARCHAR(16) NOT NULL，CHECK|SUBSCRIBE：现金申购，source_code 必为 NULL；CONVERT：来源基金→目标基金，source_code、target_code 均非空且不同|
|trade_quantity|DECIMAL(20,4) NOT NULL CHECK >0|申请金额÷目标基金参考净值，HALF_UP 保留 4 位；教学估算，不是真实确认份额|
|reference_net_value|DECIMAL(12,4) NOT NULL CHECK >0|创建时目标基金 `fund.net_value` 快照；后续净值更新不回写历史|
|item_status|VARCHAR(16) DEFAULT 'PENDING'|PENDING/SUCCESS/FAIL/REJECTED；Phase 1 决策在写 settlement/驳回的同一事务同步|
|created_at / updated_at|TIMESTAMP(6)|默认当前；updated_at ON UPDATE|

既有 `source_code/target_code/amount` 保留：`amount` 即 `tradeAmount` 的来源列，`target_code` 即目标/转入基金。新增 `idx_trade_item_order_status(order_id,item_status)`、`idx_trade_item_target_status(target_code,item_status)` 与方向/来源一致性、份额、净值、状态 CHECK。`settlement`、`correction_record`、`operation_log` 等表本阶段未改结构。

### 精度、舍入、空值与时间

- 金额用 `DECIMAL(20,2)` + BigDecimal：请求金额 >0、最多 2 位小数，拒绝多余小数而非静默截断；总和必须落在 DECIMAL(20,2) 范围。参考份额独立 DECIMAL(20,4)，超出范围拒绝。
- 权重复用既有 `DECIMAL(12,10)` 与 `Allocation` 的向下取整到最后标的吸收尾差规则，本阶段未改动。
- DB `TIMESTAMP(6)` 保存时刻；连接初始化会话时区为 `+00:00` 与 `connectionTimeZone=UTC` 一致，新 VO 以 `Instant` 输出 ISO-8601 UTC，前端按浏览器本地时区显示。
- V3 对 V2 已有交易单/明细做兼容回填（编号、来源、总金额、幂等键、方向、参考净值/份额、状态）；本机迁移前无历史交易单，回填分支未用真实历史样本验证，见 [Phase 2 日志](../development/logs/trade-order/2026-12-21-phase-2-trade-order.md)。

> 修改者签名：潘宇涵（Pan，成员 A）　|　修改时间：2026-12-21 10:12:34 +08:00

## 审查修复迁移 V5/V6（2026-12-22）

已执行的 V3/V4 不修改，新增两个迁移，最高版本 V6；开发库迁移前备份 `.local/pre-fix-v5-v6.sql`，隔离全新库一次应用 V1–V6 成功。

### V5 `rebalance_plan_account` 计划账户范围

```sql
CREATE TABLE rebalance_plan_account (
    plan_id CHAR(36) NOT NULL,
    account_id INT NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (plan_id, account_id),
    FOREIGN KEY (plan_id) REFERENCES rebalance_plan(id),
    FOREIGN KEY (account_id) REFERENCES wealth_account(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
```

- 语义：一个调仓计划创建时实际生成交易单的账户范围快照；复合主键保证同计划同账户只登记一次，外键保证计划/账户真实存在。归 A 协调的订单/计划边界数据，由 `Orders.createInternal` 与主表/明细同一事务插入；`Plans.create`/B `ManualPlans`/C `AccountRebalances→Plans` 经此入口自动登记，不要求其他模块直接写该表。
- 迁移用 `INSERT ... SELECT DISTINCT plan_id,account_id FROM trade_order WHERE plan_id IS NOT NULL` 回填既有计划实际账户；NULL plan 的建仓/差错单不在范围表。范围用于 `TradeOrderCommandServiceImpl.resolveSource` 限制追加，不能仅凭 portfolio_id 推断。计划/订单失败回滚时范围行一并回滚，无孤立计划或范围行。
- 未改 `rebalance_plan` 原有列，也未修改 B 的 `manual_portfolio_plan` 或 C 的账户表。B 远程分支自带的 `V3__manual_portfolio_plan.sql` 与本项目已执行 V3 编号冲突，需在集成时重编号为下一个可用版本，详见 ISSUES。

### V6 `trade_item.reference_net_value_date`

- `ALTER TABLE trade_item ADD COLUMN reference_net_value_date DATE NULL AFTER reference_net_value;`
- 含义：创建明细时目标基金 `fund.net_value` 快照所对应的 `fund.net_value_date`，由公共命令与旧 `Orders.createInternal` 同时保存。`reference_net_value` 继续为 DECIMAL(12,4) NOT NULL；新增日期可空仅用于 V6 前既有历史：无法确认当时日期，保持 NULL 不追溯回填，接口返回 null，前端显示“未知”。新创建若基金数据日期为空也按未知处理。
- 查询明细从 `trade_item.reference_net_value_date` 读取，不再从 `fund.net_value_date` 当前值读取；基金后续更新净值/日期不影响历史订单。精度/金额/份额/权重规则未变。

> 修改者签名：Pan　|　修改时间：2026-12-22 18:49:32 +08:00

## 2026-12-22 同步 develop 后的手动调仓迁移

新库和已采用交易单 V3 的库按默认脚本启动，V1–V6 保持 develop 的校验和，V7 新建手动调仓快照表。此前的手动调仓 V3 已按原内容保存在 `db/legacy-portfolio/`，不参与默认扫描。

仅当目标库的 `flyway_schema_history` 中版本 3 确认为 `V3__manual_portfolio_plan.sql` 时，备份后在每次启动该库时使用下面的兼容入口。开发库和隔离测试库分别判定，禁止在开发库运行写入式测试。

```powershell
.\scripts\start-backend.ps1 -LegacyPortfolioV3
# 仅当隔离测试库也使用旧手动调仓 V3 时使用以下命令
.\scripts\test-backend.ps1 -LegacyPortfolioV3
```

兼容入口在 .local 下生成独立的 Flyway 目录，保留旧 V3，以 3.1 执行交易单基础表变更，再应用 V4–V7。V7 对已有快照表不重复创建。保留 Flyway 校验，不删除历史、不执行 repair。升级后的旧库也需继续使用兼容入口。旧库切换分支前先核对该分支是否含兼容脚本。

> 修改者签名：Pan　|　修改时间：2026-12-22 19:57:59 +08:00

## Phase 3 数据使用说明（2026-12-22，无新迁移）

- Phase 3 未新增或改写任何 Flyway 脚本，继续 V1–V6；开发库/最终 A 隔离测试库最终版本 V6。`rebalance_plan_account`（V5）继续保存计划实际账户范围，但写入由统一 `TradeOrderCommandService.createPlanOrders` 的原子事务完成（先校验/锁/准备全批，再写 `rebalance_plan`→范围→订单主表/明细/CREATE日志），`Orders.create` 旧适配仍为旧手动路径登记。
- 计划重放锁定读 `rebalance_plan`，返回原订单，不按最新持仓改范围/不新增范围行；通用追加用范围/已存在订单校验，即使终态也不得换键追加同账户。历史订单 `idempotency_hash=NULL` 仍保留，由应用重建指纹判同/异内容，无需数据回填。明细 `reference_net_value_date` 快照、NULL 未知语义不变。
- 隔离副本模拟 B `685bc97` 时其 `V3__manual_portfolio_plan.sql` 与 A 已执行 V3 冲突；仅在临时副本重命名 `V7__manual_portfolio_plan.sql`，空测试库 V1→V7 成功，59 项后端通过。真实 B 分支尚未修改，develop 未合并；若某现有库已独立应用过 B 的 V3，需负责人确认兼容/重编号方案后再迁移，不得改已执行历史。副本内 `cleanup-test.sql` 增删 `manual_portfolio_plan` 仅为测试清理，不进入 A 交付。

> 修改者签名：Pan　|　修改时间：2026-12-22 19:38:48 +08:00

> 修改者签名：Pan　|　修改时间：2026-12-22 20:33:21 +08:00


## V8 自定义账户调仓目标（2026-12-24）

新增 Flyway V8__custom_account_plan.sql，custom_account_plan 保存一次计划的目标权重 JSON、预览 SHA-256 指纹，以 plan_id （CHAR(36)）关联 rebalance_plan 主键并级联删除。账户锁内确认与统一制单在同一事务，历史目标不可通过重新预览修改。无标准组合或持仓结构变更，不改写历史迁移。

> 修改者签名：Codex（受用户委托）　|　修改时间：2026-12-24 12:11:40 +08:00

### V9 调仓快照

`rebalance_order_snapshot` 以 `order_id` 为主键，关联 `trade_order.id` 并随订单删除。JSON 字段 `snapshot_data` 保存制单时的现金、持仓、目标权重及目标金额。标准、手动组合和自定义单户制单在原事务内保存，重复请求复用原记录。历史单保留原有交割信息。

> 修改者签名：Codex（受用户委托）　|　修改时间：2026-12-26 00:23:27 +08:00

### 教学净值走势和预计份额

V10 新增 fund_nav_history，联合主键为 fund_code、nav_date。教学环境启动及重置时补入 2026-12-10 至 12-17 的 6 个教学净值日，最新点读取基金当前净值。

> 修改者签名：Codex（受用户委托）　|　修改时间：2026-12-28 09:09:49 +08:00

### 按日期导入基金净值

导入按代码顺序锁定 fund 行，最新日期保存在 fund，旧值转入 fund_nav_history。早期补录不回退最新日期。开发启动仅为缺少日期的基金补初始净值。重置删除基金时级联清空历史。

> 修改者签名：Codex（受用户委托）　|　修改时间：2026-12-28 09:22:45 +08:00
