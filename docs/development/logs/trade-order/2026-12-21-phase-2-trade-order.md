# trade-order · Phase 2 基础数据与交易单模块骨架

> 分支：`feature/trade-order`　|　起点提交：`352cd1f`　|　日期：2026-12-21　|　阶段：Phase 2
> 开发与自测完成后，按用户明确授权提交并推送至 `feature/trade-order`；未合并到 `develop` 或 `main`，阶段仍待负责人验收。

## 一、目标与初始状态

- 目标：在既有单体教学工程上补齐基金基础数据服务、交易单/明细数据库与分层骨架、统一创建与查询公共服务、基础列表/详情页面、自动化测试和契约文档，为 B/C/D 提供稳定公共依赖。
- 初始工作区干净，位于 `feature/trade-order`（`352cd1f`），本地跟踪引用与 `origin/feature/trade-order` 同步；`develop` 与四条功能分支当时均指向同一提交。
- 已核对 Phase 1 文档与源码：既有双角色 JWT 登录、组合/单户调仓、交易员下单/驳回、教学网关、交割、差错重发和操作历史均已实现并通过 9 项后端测试。本阶段不重写这些业务，只以增量方式扩展数据与公共服务。
- 现有 [MODULES.md](../../../architecture/MODULES.md) 未把 `fund` 基础查询分配给 B/C/D，仓库只有 `fund` 包说明与 `fund(code,name,category)` 数据表。依据 A 的公共基础服务职责，本阶段由 A 以只读 `FundQueryService` 提供基金基础数据；未改动 B/C/D 的计算或记账职责。该归属已记入 [DECISIONS.md](../../DECISIONS.md) 供组内确认。
- 确认业务规则 I01–I05 仍处于组内/教师评审状态；本轮未把任何暂行规则升级为教师已确认规则。I06、I09、I10 等既有遗留继续保留。

## 二、实际完成内容

### 2.1 公共组件与精度规范

- 新增统一分页返回 `PageResult<T>`：`data = { items, page, size, total }`，`page` 从 1 开始、默认 20、最大 100，列表按 `created_at DESC, id DESC` 稳定排序。
- 保留统一 `ApiResponse`、`Conflict.require` 与 `ApiErrors`。`ApiErrors` 现在对任意 4xx `ResponseStatusException` 保留业务原因（HTTP 状态与 `状态码×100` 的响应 code 并用），并补充处理 JSON/枚举反序列化、参数类型转换和查询条件绑定异常为 `400 / 40000`。401、403、404、409 原语义不变。
- 新增 `OrderSourceType`（`OPEN`、`PORTFOLIO_REBALANCE`、`ACCOUNT_REBALANCE`、`CORRECTION`）、`TradeDirection`（`SUBSCRIBE`、`CONVERT`）、`OrderStatus`、`OrderKind`、`OrderItemStatus`，以及基金 `FundRiskLevel`、`FundStatus`、`FundTradeStatus`。
- 金额统一 `BigDecimal` + MySQL `DECIMAL(20,2)`：申请金额必填、大于 0、最多两位小数，规范化到两位后持久化；交易单 `total_amount = Σ 各明细 amount`，一份转换明细只计一次金额，不把转出和转入重复相加。
- 净值 `DECIMAL(12,4)`；参考份额 `DECIMAL(20,4)` 是按“申请金额 ÷ 目标基金参考净值”以 `HALF_UP` 保留 4 位小数的教学估算值，不是真实份额确认；比例沿用 Phase 1 权重 `DECIMAL(12,10)` 与 `Allocation`，A 未重写调仓算法。
- 新增 `application.yml` 的 Hikari `connection-init-sql: SET time_zone = '+00:00'`，与既有连接串 `connectionTimeZone=UTC` 对齐，修复新接口 `Instant` 读写偏移；实际数据库验证 `result.createdAt` 与 `Instant.now()` 同一时刻，页面本地时间显示正确。

### 2.2 基金基础数据服务（A 负责）

- 在既有 `fund` 表上增量扩展：`risk_level`、`net_value`、`net_value_date`、`subscription_status`、`redemption_status`、`status`、`created_at`、`updated_at`；沿用 `code` 为自然主键/基金 ID，不另建重复基金表。
- 状态：有效 `ACTIVE/INACTIVE`；申购、赎回分别取 `OPEN/SUSPENDED/CLOSED`；风险等级 `R1–R5`。数据库 CHECK 约束限制枚举与正值。
- 新增 MyBatis-Plus 实体 `Fund`、`FundMapper`、`FundQueryRequest`、`FundVO`、`FundQueryService` / `FundQueryServiceImpl`。方法：`getByCode`、`listByCodes`、`listByType`、`listActive`、`listByNetValueDate`、`query(FundQueryRequest)`、`isActive`、`canSubscribe`、`canRedeem`。缺失基金抛 404，空白/超长代码抛 400；批量查询去重、升序并省略不存在代码。
- 教学数据覆盖：F01–F06 原有六只基金补齐权益/固收/混合、R1–R5 风险与不同净值；新增 F07（指数，R5，暂停赎回）、F08（货币，R1，暂停申购）、F09（另类，R5，已停用且申赎关闭）。F01–F08 有效，F09 无效。
- `demo.sql` 用于全新 dev 教学库首次初始化；`fund-catalog.sql` 为 dev 且非 prod 的可重复 upsert，仅由 `DemoData` 在具备教学演示凭据时加载，不进入 Flyway、不会自动写入 prod。旧库升级后重启补齐 9 只基金且无重复；重复启动计数仍为 9/9。
- 基金模块只提供查询，不改真实净值、不接行情、不做因子计算。

### 2.3 交易单数据库与实体

- 新增迁移 `V3__phase2_trade_order_foundation.sql`：
  - `fund` 扩展见 2.2。
  - `trade_order` 增加 `order_no`、`portfolio_id`、`source_type`、`source_id`、`total_amount`、`created_by`、`remark`、`updated_at`、`idempotency_key`、`idempotency_hash`，并保留既有 `plan_id/kind/status/rejection/created_at`。
  - `trade_item`（既有明细表，实体名 `TradeOrderItem`）增加 `trade_direction`、`trade_quantity`、`reference_net_value`、`item_status`、`created_at`、`updated_at`；保留 `source_code/target_code/amount` 以兼容 Phase 1 全部代码。
  - V3 对可能存在的旧单/旧明细做回填：`order_no=LEGACY-…`、来源与组合快照、总金额、操作人、幂等键、方向、参考净值/份额、明细状态；旧库为空时安全跳过。旧表/旧行不删除、不重命名。
- 约束与索引：`uk_trade_order_no(order_no)`；按账户作用域的幂等唯一索引；`idx_trade_order_source(source_type, source_id)`、`idx_trade_order_account_status`、`idx_trade_order_created(created_at,id)`、`idx_trade_item_order_status`、`idx_trade_item_target_status`；组合外键和金额/状态/方向一致性 CHECK。空明细由服务拒绝，明细金额、参考净值和参考份额正数由服务与数据库双重约束。
- 新增 `V4__phase2_order_idempotency_index.sql`：将幂等唯一索引列顺序调整为 `(account_id, idempotency_key)`。原因：真实并发测试发现同一幂等键写入两个不同账户时，旧顺序在空表/末尾间隙下会触发 InnoDB 死锁；账户作用域不变，调整后重复测试通过。同时公共创建事务采用 `READ_COMMITTED`，同一账户仍由 `wealth_account` 行锁串行化。
- 新增实体 `TradeOrder`、`TradeOrderItem`，Mapper `TradeOrderMapper`、`TradeOrderItemMapper`、查询 Mapper `TradeOrderQueryMapper` 及 `resources/mapper/order/TradeOrderQueryMapper.xml`。新代码使用 MyBatis-Plus/JdbcTemplate 混合现状，不强迫其他模块迁移数据访问技术。
- 金额/份额/状态一旦进入审批或交割阶段，由后续阶段按状态机更新；本阶段创建始终为 `PENDING`，不写交割、不改持仓、不调用模拟网关。

### 2.4 交易单创建公共服务

- 新增接口 `TradeOrderCommandService.createOrder(CreateTradeOrderRequest)` 与实现 `TradeOrderCommandServiceImpl`；统一写入组件 `TradeOrderWriter` 负责主表、明细、`CREATE` 操作日志及返回重读。
- 请求字段：`sourceType`、`sourceId`、`accountId`、可选 `portfolioId`、`remark`、`idempotencyKey`、非空 `items`、`createdBy`；明细 `fundCode`（目标/转入基金）、可选 `sourceFundCode`、`tradeDirection`、`tradeAmount`。HTTP 入口用服务端 Principal 覆盖 `createdBy`，不信任请求体身份；Java 服务直接调用也执行同等手工业务校验，不依赖 Controller。
- 业务流程：校验请求形状 → `SELECT … FOR UPDATE` 锁定财富账户 → 读取实际组合并校验可选 `portfolioId` → 计算请求指纹并查幂等 → 校验来源 → 通过 `FundQueryService` 批量校验基金 → 检查账户已有 `PENDING` 单 → 生成 `TO-yyyyMMdd-12位十六进制` 业务编号 → 写主表/明细/CREATE 日志。整方法一个 Spring 事务，任意一步或任意明细持久化失败全部回滚。
- 方向规则：`SUBSCRIBE` 是现金申购目标基金，必须无来源基金且目标基金有效、可申购；`CONVERT` 为基金转换，来源与目标均须存在且不同、有效，来源可赎回、目标可申购。当前确认模型是金额驱动的等额转换，不开放纯赎回或按份额发起的交易。
- 来源/编号：`PORTFOLIO_REBALANCE` 的 `sourceId` 必须为存在且 `scope=PORTFOLIO` 的调仓计划 UUID，账户所属组合须等于计划 `subject_id`；`ACCOUNT_REBALANCE` 必须为 `scope=ACCOUNT` 且 `subject_id=accountId`；`CORRECTION` 的 `sourceId` 必须指向存在且 `FAIL` 的交割单，已关联重发则拒绝；`OPEN` 接受非空外部业务引用。计划来源同时写 `plan_id=sourceId`、`kind=REBALANCE`；差错写 `kind=CORRECTION`。`source_id` 不设全局唯一，同一计划可对应多账户。
- 幂等：幂等作用域为 `(accountId, idempotencyKey)`。请求按规范化字段、明细顺序、方向、来源/目标基金和两位小数金额生成 SHA-256 指纹；相同键+相同账户+相同指纹返回原 `TradeOrderCreatedResult` 且 `duplicate=true`，不新增主表、明细或日志；相同键+相同账户+不同内容返回 409；相同键不同账户允许，用于同一调仓计划多账户。账户行锁覆盖幂等检查、待处理检查与插入，唯一索引作为数据库兜底。
- `TradeOrderCreatedResult`：`orderId`、`orderNo`、`status`、`totalAmount`、`createdAt`、`duplicate`。
- 明确不执行：不提交网关、不生成 `settlement`、不改变 `holding/wealth_account`、不写差错记录、不把订单设为 `SUCCESS`。

### 2.5 交易单查询公共服务

- 新增 `TradeOrderQueryService`：`getOrderById(Long)`、`getOrderByNo(String)` 返回 `TradeOrderDetailVO`（主信息+`items` 按 id 升序）；`queryOrders(TradeOrderQueryRequest)` 返回 `PageResult<TradeOrderListVO>`。
- 查询条件：`orderNo`（包含匹配）、`sourceType`、`sourceId`（精确）、`accountId`、`portfolioId`、`status`、`createdFrom/createdTo`（闭区间 `Instant`）、`page`、`size`。不存在的 ID/编号 404，空结果返回 `items=[]` 与 `total=0`；非法页码/大小/时间倒置/超长字段 400。
- VO 不直接暴露实体；`TradeOrderItemVO` 给出目标基金代码/名称/类型、来源基金代码/名称（现金为空）、方向、申请金额、参考净值、净值日期、参考份额估算、明细状态。

### 2.6 HTTP 接口与权限

| 方法与路径 | 角色 | 说明 |
|---|---|---|
| `POST /api/orders` | 仅 advisor | 新公共创建入口，返回 `TradeOrderCreatedResult`；通用入口禁止创建 `CORRECTION`，差错单仍由既有 `POST /api/corrections` 由 D 编排，避免绕过 `correction_record` 关联 |
| `GET /api/orders` | advisor、trader | 分页查询，返回 `PageResult<TradeOrderListVO>` |
| `GET /api/orders/{id}` | advisor、trader | 查询详情及明细 |
| 既有 `POST /api/orders/{id}/decision`、`POST /api/plans`、`POST /api/corrections` | 原角色不变 | Phase 1 入口继续可用 |

### 2.7 既有 Phase 1 兼容

- `Orders.create(account, plan, kind, trades, actor)` 签名不变，改为适配新实体/Mapper/写入组件：计划单写计划来源与幂等键，建仓单写 `OPEN`，历史调用不需要改。
- `Orders.createCorrection(account, settlementId, leg, actor)` 供 `Corrections` 改调一行，差错单写 `sourceId=失败交割ID`、`idempotencyKey=CORRECTION:{settlementId}` 并仍由 D 写 `correction_record`。
- `Decisions` 在每笔教学执行写 `settlement` 的同一事务中同步 `trade_item.item_status`；`Orders.finish` 驳回时把待处理明细同步为 `REJECTED`。不改变网关算法、撮合/入账范围或状态机分支。
- `GET /api/workspace` 结构未删除字段，新列随 `SELECT *` 额外返回；其他四个业务路由仍由原共享组件处理。`/trade-order` 切换为新的独立列表组件，交易员既有下单/驳回入口保留，投顾仍只读；详情页读取既有 `logs` 展示操作记录，并在界面标注 Phase 4 将继续统一完善状态机/完整历史。

### 2.8 基础页面

- 新增 `frontend/src/api/tradeOrder.ts`（类型、查询参数、标签）与 `views/trade-order/TradeOrderList.vue`、`TradeOrderDetail.vue`。
- 列表：真实 `GET /api/orders`，展示交易单编号、来源、财富账户、组合、申请总金额、状态、创建时间、详情入口；支持编号、来源、账户、状态、创建时间起始/结束筛选与重置；有加载、错误告警、空数据、真分页（中文分页条、每页 10/20/50/100）。投顾界面不出现交易员操作按钮。
- 详情：真实 `GET /api/orders/{id}`，展示基础信息、来源与来源标识、账户/组合、总金额、操作人、时间、备注、逐笔方向/转出/转入基金/金额/参考净值/参考份额估算/状态；展示既有操作记录并标注 Phase 4 边界。
- 路由：`/trade-order` → 列表，`/trade-order/:id(\d+)` → 详情；共享 `App.vue` 标签页对详情路径归并到交易单管理标签。其他路由组件未重写。

## 三、修改文件清单

- 后端修改：`common/exception/ApiErrors.java`、`modules/order/Orders.java`、`modules/settlement/Decisions.java`、`modules/correction/Corrections.java`、`modules/system/DemoData.java`、`security/SecurityConfig.java`、`resources/application.yml`、`resources/demo.sql`。
- 后端新增（按包）：`common/response/PageResult.java`；`modules/fund/{dto,entity,enums,mapper,service,service/impl,vo}` 下的基金基础数据类；`modules/order/{controller,dto,entity,enums,mapper,service,service/impl,vo}` 下的交易单公共服务类；`resources/mapper/order/TradeOrderQueryMapper.xml`、`resources/fund-catalog.sql`。
- 数据库新增：`resources/db/migration/V3__phase2_trade_order_foundation.sql`、`V4__phase2_order_idempotency_index.sql`；V1/V2 原样未改。
- 测试新增：`FundQueryServiceTest`、`TradeOrderServiceTest`、`TradeOrderValidationTest`、`TradeOrderQueryServiceTest`、`TradeOrderApiTest`、`TradeOrderRollbackTest`、`TradeOrderConcurrencyTest`，以及 `src/test/resources/cleanup-test.sql`。既有 `WorkflowTest`/`AllocationTest`/`HealthTest` 原样通过。
- 前端新增：`src/api/tradeOrder.ts`、`src/views/trade-order/TradeOrderList.vue`、`TradeOrderDetail.vue`；修改 `src/router/index.ts`、`src/App.vue`。
- 文档：本日志、`docs/architecture/{ARCHITECTURE,MODULES,DATABASE}.md`、`docs/api/API_CONTRACT.md`、`docs/modules/TRADE_ORDER.md`、`docs/development/{PROGRESS,TASKS,DECISIONS,ISSUES}.md`、`docs/testing/TEST_REPORT.md`、`README.md`。所有 Markdown 追加本次实际编辑者署名与本地时间，保留历史正文和旧署名。

## 四、数据库迁移与验证记录

- 迁移前已备份本机开发库 `jinweilan` 到被 Git 忽略的 `.local/pre-phase2-v3.sql`（16 KB，含 15 张表、9 条数据 INSERT，尾部有 Dump completed），未修改原始课程资料。
- 开发库迁移：`jinweilan` Flyway V1、V2、V3、V4 均 `success=1`；重启日志 `Successfully applied 1 migration … now at version v4`。启动后教学基金 9 只、9 个不同 code；`trade_order/trade_item/operation_log/settlement/correction_record` 均 0，未写入验收交易。
- 隔离测试库：原 V1/V2 基础上升级 V3、V4 成功，最终仍为空业务数据（fund/order/item 均为 0），供下一轮测试复用。
- 全新隔离验收库 `jinweilan_phase2_accept`：最终 V4 构建从空库一次性应用 4 个迁移成功（`Successfully applied 4 migrations … now at version v4`），`DemoData` 自动写入 2 用户、4 账户、9 基金；完成浏览器验收后已 DROP，不留存于本机。开发库全程未用于写入式自动化验收。
- 迁移含旧数据回填语句，但本机开发库迁移前无历史交易单，回填分支未遇到真实旧单；旧单兼容的主证据为 Phase 1 `WorkflowTest` 生成的新数据走适配层通过。此边界如实记录，不宣称已用旧业务数据样本实测回填。

## 五、实际测试命令与结果

### 5.1 后端

环境：项目 `.local/jdk21.0.13_1`，Maven Wrapper 3.9.11，`SPRING_PROFILES_ACTIVE=test`；通过本机 DPAPI 保护的 `test.xml` 读取隔离用户，设置 `TEST_DB_URL=jdbc:mysql://127.0.0.1:3306/jinweilan_test?sslMode=REQUIRED&connectionTimeZone=UTC`、`TEST_DB_USER`、`TEST_DB_PASSWORD`（日志不记录秘密）。在 `backend` 执行：

```powershell
.\mvnw.cmd verify
```

结果：`BUILD SUCCESS`，`Tests run: 35, Failures: 0, Errors: 0, Skipped: 0`。

| 测试类 | 数量 | 覆盖 |
|---|---:|---|
| AllocationTest（既有） | 2 | 尾差守恒、已平衡不交易 |
| HealthTest（既有） | 5 | 健康、存活、故障、非法参数、匿名 `/api/orders` 401 |
| WorkflowTest（既有，真实隔离 MySQL） | 2 | Phase 1 组合/单户、驳回、超时、部分成功、重发与适配层 |
| FundQueryServiceTest | 5 | 正常/缺失、批量去重、类型/风险/状态/净值日期筛选、暂停申赎与停用、DECIMAL(12,4) 精度 |
| TradeOrderServiceTest | 5 | 单明细、多明细/参考净值与份额、组合来源、幂等重放与篡改冲突、按账户作用域及待处理冲突、创建不执行 |
| TradeOrderValidationTest | 5 | 空/非法基本字段、方向、非法金额/精度、未知/停用/暂停申赎/关闭基金、非法/不匹配计划或差错来源、明细上限 |
| TradeOrderQueryServiceTest | 4 | ID/编号详情与缺失、默认排序、全部筛选、时间闭区间、分页边界与非法查询 |
| TradeOrderApiTest（MockMvc+真实隔离库） | 3 | 401/403、非法 JSON/方向/金额、404、HTTP 创建与重放、列表筛选/时间绑定、既有 decision 兼容 |
| TradeOrderRollbackTest（无测试级事务，真实 MySQL） | 1 | 第二条明细持久化异常时主表、第一条明细、日志全回滚；同幂等键重试成功 |
| TradeOrderConcurrencyTest（3 个真实多线程场景） | 3 | 同键同账户并发只落一单且均返回原结果；同账户不同键并发仅一单成功另一 409；同键不同账户并发两单均成功 |

- 改前基线：同环境 `.\mvnw.cmd verify` 为 9 项通过。新增测试第一次并发运行时暴露真实死锁，经 V4 索引顺序与创建事务隔离级别修复后全量 35 项通过；没有把失败记录删掉或把 Mock 当真实联调。
- `scripts/test-backend.ps1` 的环境变量/隔离库与其一致；本轮直接调用 Wrapper 是为避免本机会话对 MySQL 进程可见性限制导致脚本启动检查误判，实际执行的是同一 `verify` 与同一 `test.xml` 隔离库。

### 5.2 前端

在 `frontend` 执行 `npm.cmd run build`（`vue-tsc --noEmit && vite build`）最终成功：1681 modules transformed，生成 `TradeOrderList`/`TradeOrderDetail` 等产物；类型检查无错误。

### 5.3 最小闭环与浏览器验收

- 最终后端 jar 对全新隔离验收库启动 dev 配置（仅本地教学凭据），前端使用既有 Vite 5173 代理到 8080，Chrome 159 无头模式 1440×1000、独立临时用户目录。
- 投顾登录 `tg` → 点击交易单管理：无数据时显示筛选区和“暂无符合条件的交易单”。随后用真实 HTTP 创建 4 张 PENDING 单：新 `POST /api/orders` 建仓单 1 张（账户 103、F01 现金申购、1,234.56 元）；既有 `POST /api/plans` 生成组合调仓 2 张（101 一明细 2500.00；104 两明细 4500.00）和账户调仓 1 张（102 三明细 6500.00）。它们分别写出 `OPEN`、`PORTFOLIO_REBALANCE`、`ACCOUNT_REBALANCE` 来源。
- 页面刷新读取真实分页接口：4 行按最新在前显示编号、来源标签、账户/名称、组合、金额、状态、创建时间；中文分页条“共 4 条 / 20条/页”。投顾不出现交易员按钮。
- 界面实测筛选：来源=OPEN 得 1 行；账户=101 得 1 行；状态=SUCCESS 空结果；不存在编号空结果；时间范围从本地 `datetime-local` 转 ISO 后命中 4 行；未来范围空；结束早于起始时显示后端“创建时间起始不能晚于结束时间”错误告警；重置恢复 4 行。
- 点击账户 104 组合调仓单进入 `/trade-order/3` 详情：显示基础信息、组合调仓、104·模拟账户 D、均衡组合、待处理、advisor、两笔基金转换明细（F02→F01 3,500.00/参考净值1.2356/参考份额2,832.6319；F02→F05 1,000.00/参考净值1.1520/参考份额868.0556）、既有“制单”日志与 Phase 4 提示；返回列表仍 4 行。
- 交易员 `jy` 登录落到 `/trade-order`：4 行 PENDING 均显示既有“一键下单/驳回”入口并标注沿用 Phase 1；本轮未实际点击该操作，避免把 Phase 2 写成完成了状态机扩展。
- 浏览器捕获到唯一的非 2xx 响应是上述故意触发的时间倒置 400；无未处理 JS 异常或页面崩溃。截图保存在 Git 忽略的 `.local/phase2-trade-order-{empty,list,detail,trader}.png`，仅作本机验证证据，不提交。
- 验收后隔离库已 DROP、无头 Chrome 已关闭，重新用最终 V4 jar 启动开发后端 8080；开发库仍 0 交易单、0 明细、0 日志、0 交割、0 差错、9 只基金，前端 5173 返回 200。

## 六、接口使用说明（最小示例）

模块内调用优先用 Java Service，示例测试见 `TradeOrderServiceTest` / `TradeOrderApiTest`。HTTP 最小示例（先以投顾登录取得 token，再携带 `Authorization: Bearer <JWT>`）：

```http
POST /api/orders
Content-Type: application/json

{
  "sourceType": "OPEN",
  "sourceId": "LOCAL-OPEN-001",
  "accountId": 103,
  "remark": "教学现金建仓",
  "idempotencyKey": "local-open-20261221-001",
  "items": [
    { "fundCode": "F01", "tradeDirection": "SUBSCRIBE", "tradeAmount": 1234.56 }
  ]
}
```

响应 `data` 形如 `{"orderId":1,"orderNo":"TO-20261221-XXXXXXXXXXXX","status":"PENDING","totalAmount":1234.56,"createdAt":"2026-12-21T02:08:39Z","duplicate":false}`。同一 token 再按相同请求体提交返回 `duplicate=true` 和相同 `orderId/orderNo`。

```http
GET /api/orders?sourceType=OPEN&accountId=103&status=PENDING&page=1&size=20&createdFrom=2026-12-21T01:00:00Z&createdTo=2026-12-21T03:00:00Z
GET /api/orders/1
```

完整字段、约束、错误码、事务边界与 Java 签名见 [API_CONTRACT.md](../../../api/API_CONTRACT.md)。`POST /api/orders` 的 `createdBy` 服务端会忽略客户端值并以 Principal 覆盖；`sourceType=CORRECTION` 不允许经通用 HTTP 创建，继续使用 `POST /api/corrections`。

## 七、跨模块影响与协调事项

- B/C：`Plans`、`Allocation` 未改签名和算法，`Orders.create` 接口保持不变，新增字段由适配层自动填充；同计划按账户使用同一幂等键可正常多单。建议 B/C 后续新链路优先调用 `TradeOrderCommandService`，不再直接写表。
- D：`Corrections` 仅改一行调用 `orders.createCorrection`，使差错单保留失败交割来源与确定性幂等键；`Decisions` 增加一行同步明细状态；未改提交/查询网关、交割写入和入账逻辑。请 D 在合并联调时确认这两处共享链路改动与后续状态机扩展。
- 公共配置：Hikari 会话时区对齐影响所有 JDBC 时间读写，现有接口字段不变但时间字符串更准确；MyBatis-Plus 仅新基金/订单数据访问使用，既有 JDBC 事务回滚/行锁保留。
- 安全面：新增 GET 列表/详情给双角色、POST 创建仅 advisor；既有匿名 `/api/orders/*/decision` 规则与匿名健康检查测试仍通过。
- 前端共享入口：只替换 `/trade-order` 对应组件并新增详情路由；组合调仓、账户调仓、交割、差错四个路由仍使用原共享页面，成员 B 的组合概览和 Phase 1 登录保持。

## 八、遗留问题与未验证边界

1. I01–I05 业务规则仍待教师/组内确认；本轮没有新增或擅改调仓、阈值、重发、权限生命周期规则。基金由 A 作为公共基础数据服务维护的归属也请负责人在合并前确认。
2. 当前只支持已确认的金额口径：`SUBSCRIBE`（现金→目标基金）和 `CONVERT`（来源→目标基金），不支持独立赎回、按份额发起、手续费、净值波动、真实份额确认；参考份额仅估算。I10 继续开放。
3. 公共创建只做强校验，不检查账户现金或持仓是否足够；资金/持仓充足性仍由后续真实交割/记账规则校验，本阶段不新增记账。HTTP 通用创建不允许 `CORRECTION`，Java 服务对差错来源做了失败交割/未重发校验，正式差错链路仍以 D 的 `Corrections` 为准。
4. `I06` Flyway 对 MySQL 8.4 的兼容提示仍可能存在；`I09` 全量 workspace 快照/内存令牌未改，新列表虽分页但旧 workspace 不分页；`GET /api/funds` 未暴露独立 HTTP，仅内部 Java 服务；`trade_order` V3 旧数据回填分支未有本机真实历史单样本可验证。
5. 并发仅实测 2 线程 3 个场景，不等同压力/容量测试；未验证跨进程多实例、高并发、长时间运行。新页面在 1440×1000 验收，未系统回归窄屏；既有移动端证据仍属于 Phase 1 记录。
6. 下单/驳回按钮仍是 Phase 1 既有实现，本轮只验证可见与后端 decision 兼容，不在 Phase 2 扩展状态机、完整操作历史 UI、批量下单、撤销或异步后台。

## 九、Phase 3 建议

- 先由负责人验收公共服务契约与 V3/V4 迁移（确认可在其他成员库/远程环境应用），再让 B/C 在调仓新链路中调用 `TradeOrderCommandService`；保留当前 `Orders` 适配层直到 B/C/D 完成切换。
- B/C 与 A 对同一计划的幂等键、来源 UUID、账户范围和 `portfolioId` 做联合契约测试；D 继续用 `Corrections` 写 `correction_record`，并评审是否把差错创建迁移到公共命令服务内部校验。
- Phase 3 的调仓交易单创建重点验证来源关联、重复提交、同计划多账户及异常回滚；状态机/下单/驳回增强、异步结果、历史分页与完整界面留到 Phase 4 及以后，未经确认不提前实现。

## 十、验收清单

| 验收项 | 结论 | 证据 |
|---|---|---|
| Phase 1 成果核对、公共数据类型与精度规范明确 | PASS | 初始/最终 `mvnw verify`；本日志 2.1、5.1 |
| 基金模块归属确认、本人查询服务实现 | PASS | Phase 1 无其他负责人，A 以公共基础服务实现；归属记入 DECISIONS 待组内确认；FundQueryService 与 5 项真实库测试 |
| 主表、明细表、索引约束及迁移验证 | PASS | V3/V4 在 test/dev/全新验收库成功；并发触发的索引问题已修复重测；旧数据回填分支边界见 5.1/八 |
| 实体、数据访问、创建及查询服务实现 | PASS | MyBatis-Plus Mapper/XML；Command/Query 实现与测试 |
| 参数校验、事务回滚及重复提交防护验证 | PASS | Validation 5、Rollback 1、Concurrency 3、Service 5，真实隔离 MySQL |
| 公共接口文档与调用示例 | PASS | API_CONTRACT 追加 Java/HTTP 契约及示例 |
| 列表、筛选、分页、详情读取真实数据 | PASS | npm build、Chrome 最终 V4 验收与截图，隔离库已清理 |
| 构建、自动化测试、最小业务闭环 | PASS | 35 后端测试全过；前端构建通过；HTTP 创建→持久化→查询→页面验证 |
| 项目文档、独立日志、遗留问题更新 | PASS | 本日志及同步文档，全部带姓名/时间标签 |

> 修改者签名：潘宇涵（Pan，成员 A）　|　修改时间：2026-12-21 10:19:35 +08:00
