# Phase 3 联调测试数据（成员 D）

本文件记录 Phase 3 为“组合与账户调仓”联调准备的模拟回执与失败交易测试数据。数据仅用于隔离测试库，不接入真实交易系统，也不替代组合调仓或账户调仓实现。

## 使用方式

1. 由 Flyway 在隔离测试库建立 V1/V2 表结构。
2. 先加载 `backend/src/main/resources/demo.sql`，再加载 `backend/src/test/resources/phase3/receipt-fixtures.sql`。
3. 自动验证由 `backend/src/test/java/com/jinweilan/trade/Phase3RebalanceContractTest.java` 完成：`@Sql` 在测试事务内加载两份脚本，测试结束回滚。
4. `receipt-fixtures.sql` 不得加载到开发库或生产库；共享开发库只做只读浏览。

## 夹具账户

|账户|组合|现金|持仓|用途|
|---|---|---|---|---|
|901|9（F01/F02 各 50%）|1.01|空|单户建仓，验证 1.01 元尾差分配为 0.50 / 0.51|
|902|9（F01/F02 各 50%）|1.01|F01 100.00、F02 100.00|组合调仓，验证集合匹配筛选与尾差归最后一项|
|903|1（F01/F02/F05）|0.00|F01 1000.00、F02 8000.00、F05 1000.00|部分成功，产生失败交割供差错查询使用|
|904|10（权重合计 90%）|100.00|空|非法权重合计，验证 409 异常校验|
|905|1（F01/F02/F05）|0.00|F01 1000.00、F02 8000.00、F05 1000.00|全部失败，验证失败回执与持仓不变|

## 模拟回执契约

已确认接口来自 `backend/src/main/java/com/jinweilan/trade/integration/trading/TradingGateway.java`，本地教学实现为 `TeachingGateway.java`：

- `Receipt submitOrder(Instruction instruction)`：成功返回 `Receipt(orderId, scenario)`；`TIMEOUT` 在受理前抛出 409，交易单保持 `PENDING`，不产生交割。
- `List<Execution> queryExecutionResult(Receipt reference)`：每个 `trade_item` 按 ID 顺序返回一条 `Execution(executionId, itemId, success, amount, reason)`，`executionId` 固定为 `SIM-<itemId>`。
- `SUCCESS`：每笔成功，执行金额等于指令金额，`reason` 为空。
- `FAIL`：每笔失败，执行金额 0.00，失败原因 `模拟目标基金暂停申购`。
- `PARTIAL`：第一笔成功，其余失败；失败笔规则同 `FAIL`。

以账户 903 的账户调仓单为例：

|序号|指令|场景|回执结果|
|---|---|---|---|
|1|F02 → F01，3500.00|PARTIAL|成功，`SIM-<itemId>`，执行 3500.00|
|2|F02 → F05，1000.00|PARTIAL|失败，`SIM-<itemId>`，执行 0.00，原因 `模拟目标基金暂停申购`|

## 预期结果

|场景|交易单结果|关键断言|
|---|---|---|
|901 账户建仓 SUCCESS|SUCCESS；两笔明细 0.50 / 0.51；交割两条|持仓 F01 0.50、F02 0.51、现金 0.00，总值 1.01|
|902 组合 9 调仓 SUCCESS|仅 902 生成订单，901 被跳过；两笔由现金买入 0.50 / 0.51|持仓 F01 100.50、F02 100.51、现金 0.00，总值 201.01|
|903 部分成功 PARTIAL|PARTIAL；成功笔 3500.00、失败笔 0.00|持仓 F01 4500.00、F02 4500.00、F05 1000.00；失败交割 1 条且待重发|
|905 全部失败 FAIL|FAIL；两条失败交割均为 0.00|持仓保持 1000.00 / 8000.00 / 1000.00，总值 10000.00|
|非法请求|401/403/400/409|未认证、角色不符、非法范围/编号、缺失 requestId、权重合计非 1、账户不存在|

## 覆盖的已确认接口

- `POST /api/plans`：单户、组合范围、请求编号幂等、待处理单冲突、权限与参数校验。
- `POST /api/orders/{id}/decision`：SUCCESS、FAIL、PARTIAL、TIMEOUT、非法枚举与超长驳回原因。
- `TradingGateway.submitOrder/queryExecutionResult`：模拟受理回执和逐笔执行结果。
- 只读查询核对：`GET /api/settlements`、`GET /api/corrections/failed`，用于确认失败交易数据可被交割与差错模块消费。

## 验证结果（2026-12-21）

- 环境：JDK 21.0.13.1、Maven 3.9.11、临时隔离 MySQL 8.4.10（`127.0.0.1:3306`，`jinweilan_test`，未连接开发库）。
- `mvn verify`：BUILD SUCCESS；27 项测试全部通过，0 失败、0 错误、0 跳过；其中 `Phase3RebalanceContractTest` 8 项全部通过。
- 发现并修复：请求体传入非法 `scenario` 枚举值（如 `BOGUS`）时，`HttpMessageNotReadableException` 原先落入通用异常处理返回 500。已在 `common/exception/ApiErrors` 中映射为 400/40000（`请求无效`），符合 `API_CONTRACT.md` 的非法枚举约定；随后 8 项 Phase 3 测试与全量测试通过。
- 未验证：真实外部交易网关、异步回执/重复回报、生产部署及长期并发；这些仍按 ISSUES I03 待确认。

> 修改者签名：lcy13　|　修改时间：2026-12-21 09:33:39 +08:00
