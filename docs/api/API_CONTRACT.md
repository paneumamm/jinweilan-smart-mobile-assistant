# 交易管理接口

资源基址 /api，复数名词及短横线，GET 查、POST 建、PATCH 部分更新。JSON UTF-8，时间用 ISO 8601 含时区。HTTP 状态与业务 code 并用。响应 code 为整数，message 为字符串，data 为对象或 null。拟采用 page=1、size=20（上限 100），分页 data 含 items、page、size、total，按时间和 ID 稳定排序。分页已用于交易单、交割单与差错处理查询接口，其余工作台快照接口仍不分页。

## 已发布的开发接口

GET /api/health，匿名，无请求体，查询 probe 可选字符串，默认 ready（执行 SELECT 1），live 跳过数据库。200 示例

```json
{"code":0,"message":"OK","data":{"status":"UP","database":"UP"}}
```

data.status 必填 UP 或 DOWN，database 必填 UP、DOWN 或 SKIPPED。不可用时 503/50300、两个字段为 DOWN。错误响应例 {"code":40000,"message":"请求无效","data":null}。40000 参数错误，40100 未认证，40300 禁止访问，50000 内部异常。业务冲突拟用 409xx，具体编号随用例评审。

开发环境 GET /v3/api-docs 和 /swagger-ui/index.html 为原生格式。除健康、登录及开发文档外均须携带 Authorization: Bearer <JWT>。仅允许白名单端点，API 无 Cookie 会话，CSRF 忽略 /api/**。冲突返回 409/40900，数据为空，提示原因。

## Phase 1 可用接口

请求体字段除注明外均必填。以下均以 /api 为前缀。

|方法与路径|角色|输入|响应 data|
|---|---|---|---|
|POST /login|匿名|username 字符串 1–64、password 字符串 1–72|token、role、username 三个字符串|
|GET /workspace|双方|无|funds、portfolios、accounts、orders、items、logs 六个数组|
|POST /plans|投顾|scope 为 ACCOUNT 或 PORTFOLIO，subject 为对应正整数 ID，requestId 为 UUID|交易单编号数组|
|POST /orders/{id}/decision|交易员|下单传 scenario 为 SUCCESS、FAIL、PARTIAL 或 TIMEOUT，驳回仅传 rejection 非空原因，最长 200 字|状态字符串|
|POST /corrections|投顾|settlement 为失败交割正整数 ID，target 为替代基金代码，最长 16 字符|新交易单编号|

工作台返回字段以 [Trading 类型定义](../../frontend/src/api/trade.ts) 为准。accounts 含 id、name、portfolio_id、matches 及 snapshot（cash、holdings、weights）、preview（source、target、amount）。orders 含 account_id、plan_id、kind、scope、status、rejection、created_at。items 同时提供 order_id、source_code、target_code、amount、settlement_id、outcome、executed、reason、settled_at、new_order_id。交割前结果字段为空。教学数据一次读取，未启用分页。

例如 POST /plans 的请求体为 `{"scope":"ACCOUNT","subject":103,"requestId":"0d8d2803-0d9c-406f-bece-50aab79a47ad"}`。同请求人、范围与编号重放返回原结果。POST /orders/1/decision 请求体为 `{"scenario":"SUCCESS"}` 或 `{"rejection":"重新评估配置"}`，重复决策 409。

TradingGateway.submitOrder 接受 orderId 和场景，返回教学回执。queryExecutionResult 按明细 ID 顺序给出 executionId、itemId、success、amount、reason。执行编号 SIM-明细号。仅进程内同步调用，超时场景在受理前抛冲突，不产生交割。

> 修改者签名：Pan　|　修改时间：2026-12-18 09:46:17 +08:00

## 手动调仓（投顾）

- POST /api/portfolio-plans/preview 接收必填 portfolio（正整数）、original 和 weights（基金代码到十进制比例的映射，分别为原配置和目标配置）。比例大于 0 且不超过 1，最多 10 位小数，合计为 1，删除的基金省略。返回 rows（account、cash、before、after、trades）、excluded（排除账号数组）和 previewHash。金额为元，trades 沿用原转换明细。
- POST /api/portfolio-plans 接收必填 draft（完整预览请求）、previewHash 和 requestId（UUID），返回交易单编号数组。原请求重放返回原单号。持仓或配置过期、存在待处理订单、无可制单账户等业务冲突返回 409。旧 POST /api/plans 仍可按当前标准制单。

> 修改者签名：Codex（成员 B 辅助开发）　|　修改时间：2026-12-22 12:21:05 +08:00
## Phase 2 模块查询接口（成员 D，待 A 联调确认）

以下为交割单与差错处理模块新增的只读接口，均需携带 `Authorization: Bearer <JWT>`，投顾与交易员均可访问；接口前缀 `/api`。分页沿用 `page=1`、`size=20`（上限 100），`data` 为 `{items,page,size,total}`，列表按时间倒序、ID 倒序。不新增或修改数据库表，复用 V2 结构。

|方法与路径|输入|响应 data|
|---|---|---|
|GET /settlements|查询参数均可选：account 正整数账户；outcome 为 SUCCESS 或 FAIL；kind 为 OPEN、REBALANCE 或 CORRECTION；fund 为来源或目标基金代码（≤16）；category 为基金类别（≤32）；page 默认 1；size 默认 20、上限 100|SettlementView 分页对象|
|GET /settlements/{id}|路径参数 id 为正整数交割单编号|SettlementView；不存在返回 404/40400|
|GET /corrections|查询参数均可选：account 正整数账户；status 为重发交易单状态 PENDING、SUCCESS、PARTIAL、FAIL 或 REJECTED；page、size|CorrectionView 分页对象（重发历史）|
|GET /corrections/failed|查询参数均可选：account；category 为基金类别（≤32）；state 为 ALL、UNRETRIED 或 RETRIED，默认 ALL；page、size|SettlementView 分页对象，固定 outcome=FAIL，并带重发信息|
|GET /corrections/{settlementId}|路径参数 settlementId 为原失败交割单编号|CorrectionView；不存在返回 404/40400|
|GET /corrections/{settlementId}/alternatives|路径参数 settlementId 为原失败交割单编号|替代基金数组，元素为 `{code,name,category}`；仅同类别且不同于原目标与来源；交割单不存在 404，非失败交割 409|

SettlementView 字段：settlementId、executionId、itemId、orderId、orderKind、accountId、accountName、sourceCode、sourceName、targetCode、targetName、category、amount、outcome、executed、reason、settledAt、newOrderId、retryStatus、retryAdvisor、retriedAt。未重发时 newOrderId、retryStatus、retryAdvisor、retriedAt 为 null。

CorrectionView 字段：settlementId、originalOrderId、accountId、accountName、sourceCode、sourceName、originalTargetCode、originalTargetName、category、amount、executed、reason、settledAt、newOrderId、targetCode、targetName、advisor、retryCreatedAt、status。status 为关联重发交易单当前状态。

分页上限、非正账户/编号、非法枚举值等由控制器校验返回 400/40000；未认证仍为 401/40100。既有 `POST /api/corrections` 请求与响应保持不变。

> 修改者签名：lcy13　|　修改时间：2026-12-21 09:05:00 +08:00

## Phase 2 公共服务与交易单查询接口（已实现）

2026-12-21 落地。归属：成员 A 提供并维护 `FundQueryService`、`TradeOrderCommandService`、`TradeOrderQueryService` 及 `TradeOrderController`；消费方为 B/C/D 与 A 的创建校验/页面。模块内部优先通过 Java Service 调用，HTTP 查询接口用于基础页面和最小闭环。以下新接口均已由真实隔离 MySQL 的 `TradeOrderServiceTest`/`TradeOrderQueryServiceTest`/`TradeOrderApiTest` 覆盖，整体结果见 [Phase 2 日志](../development/logs/trade-order/2026-12-21-phase-2-trade-order.md)。

### 1. Java 服务签名（包根 `com.jinweilan.trade.modules`）

```java
// fund.service（只读；基金 code 即自然主键/ID，category 即基金类型）
public interface FundQueryService {
    FundVO getByCode(String fundCode);
    List<FundVO> listByCodes(Collection<String> fundCodes);
    List<FundVO> listByType(String category);
    List<FundVO> listActive();                       // status = ACTIVE
    List<FundVO> listByNetValueDate(LocalDate date);
    List<FundVO> query(FundQueryRequest request);    // 全条件可空，code 升序
    boolean isActive(String fundCode);
    boolean canSubscribe(String fundCode);           // ACTIVE 且 subscriptionStatus = OPEN
    boolean canRedeem(String fundCode);              // ACTIVE 且 redemptionStatus = OPEN
}

// order.service（A 提供给 B/C/D）
public interface TradeOrderCommandService {
    TradeOrderCreatedResult createOrder(CreateTradeOrderRequest request);
}
public interface TradeOrderQueryService {
    TradeOrderDetailVO getOrderById(Long orderId);
    TradeOrderDetailVO getOrderByNo(String orderNo);
    PageResult<TradeOrderListVO> queryOrders(TradeOrderQueryRequest request);
}
```

`FundVO`：`code,name,category,riskLevel,netValue,netValueDate,subscriptionStatus,redemptionStatus,status,createdAt,updatedAt`。`FundQueryRequest`：`code,category,riskLevel,status,subscriptionStatus,redemptionStatus,netValueDate` 均可空；`listByType` 精确匹配 category，批量查询去重、按 code 升序、忽略不存在代码。枚举：风险 `R1–R5`；有效 `ACTIVE/INACTIVE`；申赎 `OPEN/SUSPENDED/CLOSED`。缺失代码 404，空/超长代码 400。

### 2. 创建请求 `CreateTradeOrderRequest`

|字段|类型/必填|约束与含义|
|---|---|---|
|sourceType|枚举，必填|`OPEN` 建仓、`PORTFOLIO_REBALANCE` 组合调仓、`ACCOUNT_REBALANCE` 账户调仓、`CORRECTION` 差错处理|
|sourceId|字符串，必填，≤64|来源业务标识。计划来源须为存在的 `rebalance_plan.id` 且 scope/subject 匹配；差错来源须为存在且 outcome=FAIL 的 settlement id 字符串且尚未关联 correction_record；OPEN 为调用方非空引用|
|accountId|正整数，必填|财富账户；必须存在|
|portfolioId|正整数，可选|省略时取账户归属组合快照；提供时必须与账户组合一致，否则 400|
|remark|字符串，可选，≤200|去除首尾空白，空白归一为 null|
|idempotencyKey|字符串，必填，≤64（trim 后）|按 `(accountId,idempotencyKey)` 作用域幂等，允许同键不同账户|
|items|数组，必填，1–200 条，每条非 null|交易明细，见下；空/全空明细 400|
|createdBy|字符串（非空白，≤64）|操作身份。Java 调用方必须传入；HTTP 入口以 JWT Principal 覆盖，忽略客户端提交值|

`CreateTradeOrderItemRequest`：

|字段|类型/必填|约束与含义|
|---|---|---|
|fundCode|字符串，必填，≤16|目标/转入基金代码，须存在、ACTIVE、申购状态 OPEN|
|sourceFundCode|字符串，可选，≤16|`SUBSCRIBE` 必须为空/null；`CONVERT` 必填且须存在、ACTIVE、赎回状态 OPEN，并与目标不同|
|tradeDirection|枚举，必填|`SUBSCRIBE` 现金申购目标基金；`CONVERT` 来源基金转换到目标基金。当前确认模型无纯赎回/按份额发起|
|tradeAmount|Decimal 数字，必填|申请金额（元），>0、最多两位小数、≤999999999999999999.99；总金额为各行之和，转换只计一次|

方向决定来源基金必填性；当前所有方向均按金额申请。参考净值、参考份额、明细状态均由服务生成，不接受客户端直接写入：`referenceNetValue` 取目标基金当前 `net_value` 快照（DECIMAL(12,4)）；`tradeQuantity = tradeAmount ÷ referenceNetValue` 以 HALF_UP 保留 4 位（DECIMAL(20,4)，仅估算参考，不保证真实确认份额）；初始 `status=PENDING`。

### 3. 创建结果 `TradeOrderCreatedResult`

`{ orderId:number, orderNo:string, status:"PENDING", totalAmount:number, createdAt:string(ISO-8601 Instant), duplicate:boolean }`。

- `orderNo` 格式 `TO-yyyyMMdd-12位大写十六进制`；`createdAt`/`updatedAt` 为 TIMESTAMP(6) 的 Instant。
- `duplicate=true` 表示相同幂等键+相同账户+相同规范化请求指纹命中已有单，返回原结果且未新增记录。
- 列表 VO `TradeOrderListVO`：`id,orderNo,sourceType,sourceId,accountId,accountName,portfolioId,portfolioName,kind,status,totalAmount,createdBy,remark,createdAt,updatedAt`。`kind` 为既有分类 `OPEN/REBALANCE/CORRECTION`，新公共创建中 `OPEN→OPEN`、`PORTFOLIO_REBALANCE/ACCOUNT_REBALANCE→REBALANCE`、`CORRECTION→CORRECTION`。
- 详情 `TradeOrderDetailVO extends TradeOrderListVO` 增加 `items:TradeOrderItemVO[]`（按 id 升序）。Item VO：`id,orderId,sourceFundCode,sourceFundName,fundCode,fundName,fundCategory,tradeDirection,tradeAmount,tradeQuantity,referenceNetValue,netValueDate,status`；现金申购的 `sourceFundCode/sourceFundName` 为 null。
- 分页 `PageResult<T>`：`{ items:[...], page:number(从1), size:number(默认20,1–100), total:number }`，无记录 `items=[]`。

### 4. 创建流程、事务边界与幂等规则

1. 校验请求基本字段/明细/金额精度 → `SELECT id FROM wealth_account WHERE id=? FOR UPDATE` 锁账户 → 读取账户实际组合并核对可选 portfolioId。
2. 规范化字段后构造含来源、账户、组合、操作人、备注、明细顺序/方向/基金/两位金额的规范串，取 SHA-256 存入 `idempotency_hash`。查 `(account_id,idempotency_key)`：若已存在且指纹相同返回原结果 `duplicate=true`；指纹不同 409/40900“幂等标识已用于不同的创建请求”。
3. 校验来源（计划 scope/subject、账户与计划匹配；差错失败交割及未重发）→ 批量取基金校验存在/有效/申赎状态 → 查询同账户是否已有 PENDING，若有 409/40900“账户 X 有待处理交易单”。
4. 计算总金额、参考份额，设置 `status=PENDING`、`rejection=null`、`createdBy`、`kind`、`planId`（计划来源为 sourceId，否则 null），写主表/明细/CREATE 操作日志后重读返回。

`@Transactional(isolation=READ_COMMITTED)` 包住整个 `createOrder`；任意校验或任意明细持久化异常均回滚主表、已写明细和日志。账户行锁串行化同账户并发，`uk_trade_order_idempotency(account_id,idempotency_key)`/`uk_trade_order_no` 为数据库兜底；V4 调整索引顺序并配合 READ_COMMITTED 解决同键不同账户并发插入的间隙锁死锁。幂等作用域按账户：同计划多账户可使用同一幂等键各生成一单；同账户不同键并发仅一单成功，另一返回 409。旧 `Orders.create` 适配层由 Phase 1 上游计划/账户锁保护，同样填新列。

创建服务**只生成待处理申请**：不调用 `TradingGateway`、不写 settlement、不改 holding/wealth_account、不写 correction_record、不更新为成功。HTTP 通用创建禁止 `CORRECTION`，差错处理继续由 D 的 `POST /api/corrections` 编排并在同事务写 `correction_record`。

### 5. HTTP 接口（前缀 `/api`）

|方法与路径|角色|输入|成功 data|
|---|---|---|---|
|POST `/orders`|仅 advisor|`CreateTradeOrderRequest` JSON；`createdBy` 被 Principal 覆盖；`sourceType=CORRECTION` 返回 400，提示使用 `/api/corrections`|`TradeOrderCreatedResult`|
|GET `/orders`|advisor、trader|查询参数见下，均可选|`PageResult<TradeOrderListVO>`|
|GET `/orders/{id}`|advisor、trader|路径 id 正整数|`TradeOrderDetailVO`|

GET `/orders` 查询参数：`orderNo`（≤32，包含匹配）、`sourceType`（四枚举）、`sourceId`（≤64 精确）、`accountId`（正整数）、`portfolioId`（正整数）、`status`（`PENDING/SUCCESS/PARTIAL/FAIL/REJECTED`）、`createdFrom`/`createdTo`（ISO-8601 带时区，如 `2026-12-21T01:00:00Z` 或 `+08:00`，闭区间且 from ≤ to）、`page`（≥1 默认 1）、`size`（1–100 默认 20）。排序 `created_at DESC, id DESC`；无结果 200 空 items。列表账户名/组合名来自真实关联，未知账户/组合条件返回空。`GET /orders/{id}` 不存在 404/40400“交易单不存在: id”。

错误：业务/参数异常用统一 `{code,message,data:null}`。400/40000（字段为空/越界、方向与来源不符、金额非法或超过两位小数、非法枚举/JSON/时间格式、分页越界、时间倒置、账户不存在 404/40400、基金/来源计划/交割不存在 404/40400、基金停用或暂停申赎/账户已有 PENDING/幂等冲突/不可重发等 409/40900）。401/40100 未认证；403/40300 角色不符（如 trader 调用 POST `/orders`、advisor 调用 decision）。未知系统异常 500/50000。安全规则仍然白名单默认拒绝，CSRF 忽略 `/api/**`，无 Cookie 会话。

### 6. 最小调用示例

```http
POST /api/login
{"username":"tg","password":"123456"}
```

本地 dev 教学快捷登录成功后取 `data.token`。再：

```http
POST /api/orders
Authorization: Bearer <JWT>
Content-Type: application/json

{
  "sourceType":"OPEN",
  "sourceId":"LOCAL-OPEN-001",
  "accountId":103,
  "remark":"教学现金建仓",
  "idempotencyKey":"local-open-20261221-001",
  "items":[{"fundCode":"F01","tradeDirection":"SUBSCRIBE","tradeAmount":1234.56}]
}
```

响应示例：

```json
{"code":0,"message":"OK","data":{"orderId":1,"orderNo":"TO-20261221-10B0A283623B","status":"PENDING","totalAmount":1234.56,"createdAt":"2026-12-21T02:08:39Z","duplicate":false}}
```

同请求体重放返回相同 `orderId/orderNo` 且 `duplicate:true`。然后 `GET /api/orders?sourceType=OPEN&accountId=103&status=PENDING&page=1&size=20` 与 `GET /api/orders/1`。Java 最小调用/DTO 示例见 `TradeOrderServiceTest`；HTTP 示例/权限/异常见 `TradeOrderApiTest`。现有 `/api/plans`、`/api/corrections`、`/api/orders/{id}/decision`、`/api/workspace`、`/api/health` 契约保持兼容，新增字段不改变既有 data 结构。

> 修改者签名：潘宇涵（Pan，成员 A）　|　修改时间：2026-12-21 10:12:34 +08:00

## 审查修复增量契约（2026-12-22，已实现并验收）

以下内容更新/补充上文 Phase 2 契约；原历史章节保留。归属仍为成员 A，字段以本节为最新。

### 1. 基金交易限制（所有制单入口 + 执行前复核共用）

`FundTradeValidator.requireTradable(List<Leg>)` 为内部公共校验组件，不新增 HTTP 接口、不改变基金/订单既有请求字段。规则：

|明细类型|目标基金|来源基金|
|---|---|---|
|现金申购 `SUBSCRIBE`/`source=null`|必须存在、`status=ACTIVE`、`subscriptionStatus=OPEN`|不适用（提供了来源基金按原参数规则 400）|
|基金转换 `CONVERT`/有 `source`|同上|必须存在、`status=ACTIVE`、`redemptionStatus=OPEN`，且与目标不同|

不存在 → 404/40400“基金不存在: 代码”；目标停用 → 409/40900“基金已停用: 代码”；目标不可申购 → 409“基金当前不可申购: 代码 (状态)”；来源停用 → 409“来源基金已停用: 代码”；来源不可赎回 → 409“来源基金当前不可赎回: 代码 (状态)”。任一明细失败整笔创建回滚（无单/明细/日志/孤立计划/范围行/差错关联）；执行前复核失败回滚且订单/明细仍 `PENDING`、无交割/持仓/现金变化。`POST /api/orders`、`POST /api/plans`（PORTFOLIO/ACCOUNT）、`POST /api/corrections` 与既有 decision 全部适用。

### 2. 计划来源必须属于创建时确定的账户范围

- 新表 `rebalance_plan_account(plan_id,account_id)` 记录计划创建时实际制单账户，同一事务写入；既有历史由 V5 从 `trade_order.plan_id/account_id` 回填。
- `POST /api/orders` 的 `sourceType=PORTFOLIO_REBALANCE` 或 `ACCOUNT_REBALANCE`：除计划存在、scope/subject 与账户匹配外，账户必须已登记于该计划范围；否则 **409/40900 `message="财富账户不在来源调仓计划确定的范围内"`**、`data=null`，不新增订单/明细/日志/范围，不影响账户现金/持仓。`sourceType=CORRECTION` 仍仅允许 D 的 `POST /api/corrections` 编排（通用 POST 仍 400）。
- `POST /api/plans` 响应/幂等不变：同 advisor、scope、subject、requestId 重试返回原订单编号数组；新请求返回实际制单账户（如组合 1 的 `[101,104]`）。`Plans.create` 失败（含基金限制）整批回滚，不留孤立 `rebalance_plan` 或范围登记。账户范围以计划创建时实际制单账户为准，不能因 `wealth_account.portfolio_id` 相同追加 102。

### 3. 列表/详情字段更新

| 模型/字段 | 最新类型/含义 |
|---|---|
| `TradeOrderListVO.rejection` / `TradeOrderDetailVO.rejection` | `string\|null`，独立返回 `trade_order.rejection` 驳回原因原文；与 `remark` 分开，备注永不被覆盖 |
| `TradeOrderItemVO.referenceNetValueDate` | `string(date "YYYY-MM-DD")\|null`，创建明细时保存的目标基金参考净值对应日期快照。**替代原 Phase 2 字段 `netValueDate`**；V6 前历史明细无法确认时为 `null`，页面显示“未知”，不回填当前基金日期 |
| `TradeOrderItemVO.referenceNetValue` | DECIMAL(12,4) 创建时快照，基金后续改净值不回写历史 |
| 其他列表/详情字段 | 与上文一致；`remark` 原请求备注仍返回 |

示例（已驳回详情节选）：`{"status":"REJECTED","rejection":"重新评估配置：风险等级不匹配","remark":"原始备注：请保留","items":[{"fundCode":"F01","referenceNetValue":1.2356,"referenceNetValueDate":"2026-12-18","status":"REJECTED"}]}`。查询接口 `GET /api/orders`、`GET /api/orders/{id}` 均无需新增参数，原筛选/分页/排序不变；`TradeOrderCreatedResult` 不变。

### 4. 成员 C 接入基金公共契约（供账户侧接入，由 C 修改其分支）

- `FundQueryService` 字段/枚举/空结果约定见上文第 1 节及实现：`FundVO` 含 `code,name,category,riskLevel,netValue,netValueDate,subscriptionStatus,redemptionStatus,status,createdAt,updatedAt`；`getByCode` 缺失 404；`listByCodes` 去重排序并省略未知；`listByType` 未知返回空列表；`listActive` 仅 ACTIVE；`listByNetValueDate(null)` 400；`query(null)` 返回全部升序；`isActive/canSubscribe/canRedeem` 未知返回 false。教学目录为 9 只（F01–F09），不再是最初 6 只。C 的账户/持仓服务字段与接入方式由 C 负责调整和验证，A 未改 C 分支。
- 测试/验收证据、B `ManualPlans` 经 `Orders.create` 自动继承、以及 B 远程 V3 迁移编号冲突待协调事项见 [审查修复日志](../development/logs/trade-order/2026-12-22-review-fixes.md)。

> 修改者签名：Pan　|　修改时间：2026-12-22 18:49:32 +08:00

> 修改者签名：Pan　|　修改时间：2026-12-22 19:53:44 +08:00

## Phase 3 计划制单增量契约（2026-12-22，已实现自测、待审查）

本节为最新增量，前文保留；核心实现 `TradeOrderAssembler`、`TradeOrderCommandService.createPlanOrders`。**无新增/变更 HTTP 路径或响应格式**，`POST /api/plans` 仍返回 `ApiResponse<List<Long>>` 订单 ID 数组，只把实际持久化委托给统一原子服务。新受限入口仅供计划模块 Java 调用，普通 HTTP `/api/orders` 不提供登记/扩展范围，仍拒绝 CORRECTION。

### 1. 新增 Java 类型与签名

```java
public interface TradeOrderCommandService {
    TradeOrderCreatedResult createOrder(CreateTradeOrderRequest request); // 通用创建，语义保持并兼容历史无指纹
    PlanOrderBatchResult createPlanOrders(CreatePlanOrdersRequest request); // 本期新增：原子计划批次
}
public enum PlanScope { PORTFOLIO, ACCOUNT }
public record CreatePlanOrdersRequest(
    @NotNull PlanScope scope, @NotNull @Positive Integer subjectId,
    @NotBlank @Size(max=64) String createdBy, @NotNull UUID requestId,
    @NotNull @Size(max=500) List<@NotNull @Valid PlanAccountOrderRequest> orders) {}
public record PlanAccountOrderRequest(
    @NotNull @Positive Integer accountId, @NotNull OrderKind kind, // 仅 OPEN / REBALANCE
    @NotEmpty @Size(max=200) List<@NotNull @Valid CreateTradeOrderItemRequest> items) {}
public record PlanOrderBatchResult(String planId, PlanScope scope, int subjectId, String createdBy,
    boolean duplicate, List<TradeOrderCreatedResult> orders) { public List<Long> orderIds(); }
```

`CreateTradeOrderItemRequest` 字段/规则沿用上节（`fundCode`目标、`sourceFundCode`、`tradeDirection`、`tradeAmount`）；`createdBy` 由受信任计划流程传入认证投顾名，HTTP 仍只取 Principal。`PlanOrderBatchResult.orders` 按账户 ID 升序；首次各 `duplicate=false`，同 requestId 重放 `duplicate=true` 且为原订单；`orderIds()` 供兼容旧 `Plans.create` 返回。

### 2. 计划/账户/来源语义

| scope | 合法主体与账户 | 允许 kind | 落库 sourceType/幂等键 |
|---|---|---|---|
|PORTFOLIO|subjectId 为组合 ID，每个提案账户实际 `portfolio_id` 必须等于它；不得加入同组合但不在提案/原范围的账户|仅 REBALANCE|`PORTFOLIO_REBALANCE`；`plan_id=source_id=idempotency_key=requestId`，每户独立行共享计划键|
|ACCOUNT，调仓|subjectId 为账户 ID，提案只能该账户|REBALANCE|`ACCOUNT_REBALANCE`|
|ACCOUNT，计划内现金建仓|同上；保留旧分类|OPEN|`kind=OPEN`、`source_type=OPEN`、`plan_id=requestId` 保留计划关联，重放查回原单|
|通用单笔计划来源|`createOrder` 的 PORTFOLIO_REBALANCE/ACCOUNT_REBALANCE 必须计划存在、scope/subject/advisor 与操作人及账户匹配、账户在已登记范围；已有该计划该账户订单（任何状态）拒绝追加|仅已存在 PENDING→REBALANCE 语义|来源计划 UUID；`(accountId,idempotencyKey)` 幂等|
|CORRECTION|仍仅 D `POST /api/corrections`；通用 POST 拒绝，Java 通用命令作为 D 编排兼容校验|专用|失败 settlement id、`CORRECTION:{id}`、`correction_record` 不动|

规则沿用 `FundTradeValidator`/`TradeOrderAssembler`：SUBSCRIBE 目标有效可申购；CONVERT 目标有效可申购且来源有效可赎回；金额正数最多两位/上限，转换只累计一次；保存参考净值快照、日期（空未知）、HALF_UP 四位估算份额；仅创建 PENDING，不改现金/持仓/网关/交割。错误使用 `ResponseStatusException`：草案/归属/主体/kind 不合法 400，账户/计划不存在 404，权限归属/重复追加/PENDING/幂等/基金不可交易等 409。

### 3. 幂等、事务与并发承诺

- **首次提交**：计划模块完成匹配/选户后在可信事务中调用 `createPlanOrders`；服务按账户升序行锁，首次校验全部提案与 PENDING 后同事务插计划/登记实际范围/各户订单/明细/CREATE 日志；任一失败全部回滚（无孤立计划、范围、明细或日志），修正后用原 requestId/内容重试。
- **计划重放**：相同 requestId 锁定计划行后返回原订单（包括已成功/驳回的终态），不按最新持仓重选账户、不重新校验基金、不新增；同 UUID 被不同 advisor/scope/subject 使用返回 409。通用单键同账户同内容返回原 `duplicate=true`，异内容 409；历史 `idempotency_hash=NULL` 的订单按持久化来源/明细重建指纹后同内容可重放、异内容 409。换新 key 向原计划已制单账户追加（即使原单已驳回）409“来源计划已为该账户制单，不能重复追加”；新 requestId 为新计划。
- **锁/隔离**：新 `createOrder`、`createPlanOrders` 最外层 `READ_COMMITTED`；锁顺序统一账户 ID 升序→计划；幂等/待处理/计划读取均锁定读，故即使被调用方外层事务（如 C `AccountRebalances` 默认 RR）包裹也读取最新已提交状态。同账户不同键并发仅一 PENDING；同键同内容并发两线程均得原单；同键异内容恰一成功一409；同键不同账户可并发成功。计划、范围、所有主明细/日志原子提交/回滚（真实多线程/真实事务证据见 Phase 3 日志）。

### 4. B/C 调用与兼容

- B 组合/手动：汇总已选有效账户的 `PlanAccountOrderRequest(accountId, REBALANCE, items)` 后调用 `createPlanOrders(PORTFOLIO, portfolioId, actor, requestId, proposals)`；重试必须复用 requestId，不重新预览选户。B 现网 `ManualPlans` 仍调旧 `Orders.create` 可工作（签名/ID 返回保持，装配/写入规则统一），模拟合并已验证预览/金额/重放；后续由 B 逐步迁移。
- C 账户：`createPlanOrders(ACCOUNT, accountId, actor, requestId, List.of(new PlanAccountOrderRequest(accountId, kind, items)))`；`kind=OPEN` 为现金建仓，否则 REBALANCE。现有 `AccountRebalances.create→Plans.create` 已自动使用新服务，无需改 REST/前端；C 负责将旧 `fund/Funds` 接入本契约的 FundQueryService（字段/状态/空结果见上节），A 未改写 C 分支。
- 最小可运行 Java 示例、T01–T09 逐项请求/返回/数据库计数见 [Phase 3 日志](../development/logs/trade-order/2026-12-22-phase-3-trade-order.md)；HTTP 现有 `/api/plans` 示例仍 `{"scope":"PORTFOLIO","subject":1,"requestId":"<UUID>"}`，成功 `data:[1,2]`，相同 body 重试返回同数组。

> 修改者签名：Pan　|　修改时间：2026-12-22 19:38:48 +08:00

## 账户调仓 Phase 3 增量契约（2026-12-23，成员 C）

本节为 C 账户调仓新增只读预览接口说明，前文 Phase 1/2/3 契约保留；`POST /api/plans`、`GET /api/workspace`、交易单查询格式均不变。

### 1. 调仓预览

|方法与路径|角色|输入|成功 data|
|---|---|---|---|
|GET `/account-rebalances/{account}/preview`|advisor、trader|路径 `account` 为正整数账户 ID|`AccountRebalancePreview`|

`AccountRebalancePreview` 字段：`accountId`、`accountName`、`portfolioId`、`cash`、`cashWeight`、`targetCash`、`totalAssets`、`matches`、`kind`（`OPEN`/`REBALANCE`/`NONE`）、`rows`、`trades`、`hasPendingOrder`、`executable`、`issues`。

- `rows[]`：`fundCode`、`fundName`、`category`、`actualAmount`、`actualWeight`、`targetWeight`、`targetAmount`、`deviationAmount`、`deviationWeight`、`status`（`BALANCED`/`UNDER`/`OVER`/`MISSING`/`EXTRA`）。金额两位小数，占比按总资产计算并保留六位小数。
- `trades[]`：`source`（现金申购为 `null`）、`target`、`amount`、`referenceNetValue`、`quantity`（按参考净值折算的估算份额，目标净值不可用时为 `null`）。
- `executable=true` 表示无校验问题、无待处理交易单且存在交易指令；存在待处理交易单时 `issues` 包含 `账户 {id} 有待处理交易单，请先处理后再调仓`。
- 账户不存在返回 409/40900（`财富账户不存在`），与既有 `POST /api/plans` 的账户冲突口径一致。预览只读，不创建交易单、不修改现金或持仓。
- 校验覆盖：权重合计必须为 1、基金数据缺失、目标净值为空或非正、现金不足、来源基金可用持仓不足、金额正数且最多两位小数、参考份额精度与范围、基金有效性和申赎限制、权重合法但无需调仓、空账户资产为 0 等；具体原因通过 `issues` 返回。
- 权限：`SecurityConfig` 为 `GET /api/account-rebalances/*/preview` 增加 `SCOPE_advisor`、`SCOPE_trader`；确认制单仍通过 `POST /api/plans`，`scope=ACCOUNT`、`subject=accountId`、`requestId` 为 UUID，仅投顾可调用。

> 修改者签名：hc　|　修改时间：2026-12-23 18:39:19 +08:00

> 修改者签名：Pan　|　修改时间：2026-12-22 20:33:21 +08:00

## Phase 4 决策/历史接口增量（2026-12-22，已实现自测待审查）

### `POST /api/orders/{id}/decision`（路径/统一响应/成功状态字符串保持）

|字段|契约|
|---|---|
|认证|仅已认证交易员 `SCOPE_trader`；匿名401/40100、投顾403/40300；操作人取 Principal|
|请求|`{"scenario":"SUCCESS"}`（仅 SUCCESS/FAIL/PARTIAL/TIMEOUT）；或 `{"rejection":"原因"}`。两字段同时提供、均未提供、未知场景、坏JSON、非法原因为400/40000；rejection 先 trim，空→400“驳回原因不能为空”，trim后>200→400，合法保存trim原文1–200字。原备注不被覆盖|
|业务错误|不存在订单409/40900“交易单不存在或已处理”；终态重复或交叉409/40900“交易单已处理: STATUS”；TIMEOUT由模拟网关409“模拟超时，未执行。交易单保持待处理状态”；单明细 PARTIAL 409“部分成功需要多笔明细”（网关前）；当前基金停用/不可申赎409；校验失败无业务写入|
|成功 data|`"SUCCESS"`/`"FAIL"`/`"PARTIAL"`/`"REJECTED"`；HTTP200|

- 执行前校验订单状态、至少一明细、单明细禁PARTIAL、当前基金状态；暂停基金禁止执行但允许整单驳回。成功/失败/部分成功严格按数据库全部原始明细逐笔结果汇总，主单与明细/交割/入账/终态日志同事务；TIMEOUT/校验失败/技术异常整个回滚保持PENDING。重复/终态请求在网关前拒绝，无自动重试。
- 模拟网关返回契约不变；DUMMY/非法测试替身仅验证事务。有效模拟FAIL仍产生 executed=0、reason非空的失败交割但不改资产，替换继续走D `/api/corrections`。

### `GET /api/orders/{id}/logs`

- 权限：匿名401/40100；投顾、交易员均只读200。路径id为正整数，不存在404/40400“交易单不存在: id”；`page`默认1≥1；`size`默认20、范围1..100；非法数字/越界400/40000；空历史或越界页返回200空`items`且保留真实`total`、请求page/size。
- `data` 为统一 `PageResult`：`{items:[{id,orderId,orderNo,actor,action,occurredAt}],page,size,total}`。`id`为operation_log日志ID；`occurredAt`为UTC Instant ISO字符串，缺失null；`actor/action`来自审计，空/缺失不补造，页面显示未知。固定 `created_at ASC, id ASC` 稳定升序；只返回该订单日志，不依赖workspace。
- 每张新单恰一次`CREATE`；每次有效终态恰一条对应SUCCESS/FAIL/PARTIAL/REJECTED日志；重复被拒绝、TIMEOUT、校验失败、回滚无终态日志。无新迁移。

### 列表/详情增量字段

- `TradeOrderListVO`/详情新增 `itemCount`（整数，明细笔数），用于确认框展示与单明细PARTIAL禁用；列表/详情既有分页筛选/排序不变。
- `TradeOrderItemVO`新增 `failureReason`（string|null）：仅从`settlement.reason`读取失败明细可靠原因，无交割/成功腿为null；前端失败明细显示原因，缺失显示未知提示，不推断。`tradeQuantity`继续为参考估算，不是实际成交份额。

### HTTP 最小示例（隔离 `jinweilan_phase4_accept`，本机教学账号）

```json
POST /api/orders/2/decision   {"scenario":"SUCCESS"}  → 200 {"code":0,"data":"SUCCESS",...}
POST /api/orders/3/decision   {"rejection":"  风险等级不匹配，请重新评估  "} → 200 data "REJECTED"（保存trim）
POST /api/orders/1/decision   {"scenario":"SUCCESS"}  → 409 {"code":40900,"message":"交易单已处理: REJECTED",...}
GET  /api/orders/3/logs?page=1&size=20 → 200 data {items:[CREATE…,REJECTED…],total:2,...}
```

B/C 制单调用 `createPlanOrders`、PR #4账户→订单锁序均保持；D共享契约和临时模拟结果见 [Phase 4 日志](../development/logs/trade-order/2026-12-22-phase-4-trade-order.md)。

> 修改者签名：Pan　|　修改时间：2026-12-22 21:02:14 +08:00

## Phase 5 交割/差错接口集成确认（2026-12-23，待审查）

- HTTP `POST /api/orders/{id}/decision` 路径/请求/成功状态/错误契约沿用 Phase4，不回退PR4锁序；网关后的回执由 D `SettlementReceipts.ingest` 唯一入账。D 直接回执契约细化：同执行号同内容重复可幂等合并（终态相同回执幂等返回），同执行号内容冲突/已有交割明细重复/不完整返回409并回滚；HTTP 终态重复仍由 A 网关前拒绝，不重复入账。
- D 已合并的只读/重发接口：`GET /api/settlements`（account/outcome/kind/fund/category/page/size）、`GET /api/settlements/{id}`、`GET /api/corrections/failed`（account/category/state=ALL|UNRETRIED|RETRIED/page/size）、`GET /api/corrections/{settlementId}/alternatives`、`POST /api/corrections {settlement,target}` advisor、`GET /api/corrections`（account/status/page/size）、`GET /api/corrections/{settlementId}` 详情。settlements/corrections GET 两角色只读，匿名401；POST corrections匿名401/trader403/advisor成功；重复重发409/40900。字段以合并的D模型为准，无新迁移。
- 真实HTTP例：103建仓FAIL→settlements FAIL total3；F05 settlementId3 alternatives仅F06/混合；POST resend→data2，新单#2 CORRECTION PENDING2000；重复→409；UNRETRIED2/RETRIED1；新单SUCCESS→新settlement id4 SIM-4 F06 SUCCESS executed2000，原FAIL仍3，history sid3 F05→F06 newOrder2 statusSUCCESS，现金10000→8000/新增F06持仓2000。完整见 [A Phase5日志](../development/logs/trade-order/2026-12-23-phase-5-trade-order.md)。

> 修改者签名：Pan　|　修改时间：2026-12-23 18:32:25 +08:00

> 修改者签名：Pan　|　修改时间：2026-12-23 19:39:48 +08:00


## 自定义账户调仓接口（2026-12-24）

|方法与路径|请求 / data 响应|权限|
|---|---|---|
|POST /api/account-rebalances/{account}/custom-preview|{"weights":{"F02":"0.5","F06":"0.5"}} / {preview,previewHash}|advisor|
|POST /api/account-rebalances/{account}/custom-plans|{draft:{weights},requestId,previewHash} / 订单 ID 数组|advisor|
|GET /api/account-rebalances/{account}/custom-plans|无请求体 / [{planId,weights}]，最新 100 条|advisor、trader|

标准预览及 POST /api/plans 保持原路径。权重以比例传输，正值、最多 10 位小数、合计 1；基金或持仓变更导致预览指纹变化时拒绝确认（409）；请求编号同内容重放返回原订单，跨模式/异内容冲突。字段、角色、限制依据现有交易模型。

> 修改者签名：Codex（受用户委托）　|　修改时间：2026-12-24 12:11:40 +08:00

### 调仓结果查询

投顾和交易员通过 `GET /api/orders/{id}/rebalance-result` 查询。传入原单或任一关联差错单，均返回原单的结果。未登录返回 401，订单不存在返回 404。

- `rootOrderId`、`accountId`、`status` 对应原单。 `planned` 为原单申请总额，`executed` 为原单及重发的成功交割总额。
- `rows` 按基金展示 `before`、`target`、`actual` 和 `difference`，差额为实际减目标。现金使用空代码。权重 `targetWeight`、`actualWeight` 以 1 表示 100%。`categories` 按基金类别汇总。 `remaining` 为各项缺口合计。
- `attempts` 保留每笔的订单、明细、交割、金额、状态及原因。 `parentSettlementId` 指向上次失败交割，`nextOrderId` 指向重发单。
- 缺少快照时 `hasSnapshot=false`，`remaining=null`，两组对比为空，仍返回执行记录。

> 修改者签名：Codex（受用户委托）　|　修改时间：2026-12-26 00:23:27 +08:00

### 教学数据重置

`GET /api/workspace` 返回 `demoResetAvailable`，仅在 dev 且非 prod 时为 true。投顾通过 `POST /api/demo/reset` 提交 `{"confirmation":"RESET_DEMO","latestOrderId":11}`，编号取工作台最新交易单 ID，空列表取 0。确认缺失返回 400，新单出现返回 409。匿名访问返回 401，交易员或非教学环境返回 403。成功后重新读取工作台。
> 修改者签名：Codex（受用户委托）　|　修改时间：2026-12-26 15:57:24 +08:00

### 教学净值走势和预计份额

GET /api/workspace 的 funds[] 新增 navHistory（按日期升序的 date、value，含当前净值，最多 7 点）和 dailyChangePct（百分数，保留两位，历史不足为 null）。账户 preview 和 POST /api/portfolio-plans/preview 的交易指令新增 referenceNetValue（调入净值）及 quantity（金额除以调入净值，四舍五入到 4 位，净值不可用时为 null）。

> 修改者签名：Codex（受用户委托）　|　修改时间：2026-12-28 09:09:49 +08:00

### 按日期导入基金净值

投顾 POST /api/fund-nav/import 接收 {"rows":[{"code":"F01","date":"2026-12-21","value":"1.2400"}],"overwrite":false}，每批 1 至 2000 行，净值为正，最多 8 位整数和 4 位小数。返回 added、changed、unchanged。重复键、未知基金或未授权覆盖返回 409，整批回滚。投顾和交易员 GET /api/fund-nav?date=2026-12-21 仅返回当天有净值的基金及截至当天最近 7 个净值日，其他属性为当前基金资料。

> 修改者签名：Codex（受用户委托）　|　修改时间：2026-12-28 09:22:45 +08:00

### 基金详情时间筛选

投顾和交易员可调用 GET /api/fund-nav/history?code=F01&start=2026-12-01&end=2026-12-28。含起止日，返回按日期升序的 date、value、daily、total。daily 与前一净值日比较，缺少前值时为 null。total 相对区间首笔。涨跌以百分数计，保留两位。空区间返回空数组。

> 修改者签名：Codex（受用户委托）　|　修改时间：2026-12-28 09:34:46 +08:00
