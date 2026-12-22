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

## 手动调仓（投顾）

- POST /api/portfolio-plans/preview 接收必填 portfolio（正整数）、original 和 weights（基金代码到十进制比例的映射，分别为原配置和目标配置）。比例大于 0 且不超过 1，最多 10 位小数，合计为 1，删除的基金省略。返回 rows（account、cash、before、after、trades）、excluded（排除账号数组）和 previewHash。金额为元，trades 沿用原转换明细。
- POST /api/portfolio-plans 接收必填 draft（完整预览请求）、previewHash 和 requestId（UUID），返回交易单编号数组。原请求重放返回原单号。持仓或配置过期、存在待处理订单、无可制单账户等业务冲突返回 409。旧 POST /api/plans 仍可按当前标准制单。

> 修改者签名：Codex（成员 B 辅助开发）　|　修改时间：2026-12-22 12:21:05 +08:00
