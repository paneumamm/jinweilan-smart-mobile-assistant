# 模块划分

后端业务代码位于 `backend/src/main/java/com/jinweilan/trade/modules`。

| 模块 | 职责 |
| --- | --- |
| `fund`、`portfolio`、`account`、`position` | 维护基金目录、组合目标、账户和持仓 |
| `portfolio_rebalance` | 组合匹配、调仓计算、手动配置预览和制单 |
| `account_rebalance` | 账户资产对比、单户调仓及现金建仓 |
| `order` | 统一创建和查询交易单，维护状态与幂等规则 |
| `settlement` | 交易决策、模拟回执处理和逐笔交割查询 |
| `correction` | 失败交割、候选替代基金及差错重发 |
| `audit`、`system` | 操作记录、工作台查询和健康检查 |

认证位于 `security`，模拟网关位于 `integration/trading`。调仓模块通过订单服务提交制单，交割服务负责逐笔执行结果的入账，差错模块通过订单服务创建新单。独立业务页面与模块说明见[业务需求](../requirements/REQUIREMENTS.md)。
