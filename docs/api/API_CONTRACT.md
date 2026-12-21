# 交易管理接口

资源基址 /api，复数名词及短横线，GET 查、POST 建、PATCH 部分更新。JSON UTF-8，时间用 ISO 8601 含时区。HTTP 状态与业务 code 并用。响应 code 为整数，message 为字符串，data 为对象或 null。拟采用 page=1、size=20（上限 100），分页 data 含 items、page、size、total，按时间和 ID 稳定排序。分页尚未实现。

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
