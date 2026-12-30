# REST 接口

接口前缀为 `/api`。除健康检查与登录外，业务请求须携带 `Authorization: Bearer <token>`。响应结构为 `{code, message, data}`，其中 `code=0` 表示成功。分页结果包含 `items`、`page`、`size` 和 `total`，默认第 1 页、每页 20 条，最多 100 条。

| 方法与路径 | 权限 | 用途和主要参数 |
| --- | --- | --- |
| `GET /health` | 公开 | 检查后端和数据库状态 |
| `POST /login` | 公开 | 传入 `username` 和 `password`，返回 `token`、角色及用户名 |
| `GET /workspace` | 双角色 | 返回基金、组合、账户、交易单、明细及日志 |
| `GET /account-rebalances/{account}/preview` | 双角色 | 查询账户、实际和目标持仓、拟交易明细及可执行状态 |
| `POST /plans` | 投顾 | 提交标准调仓。传入 `scope`（`ACCOUNT` 或 `PORTFOLIO`）、对应账户或组合 ID `subject`、UUID `requestId`，返回订单 ID 列表 |
| `POST /portfolio-plans/preview` | 投顾 | 传入组合 ID `portfolio`、当前权重 `original` 和目标权重 `weights`，返回账户预览与 `previewHash` |
| `POST /portfolio-plans` | 投顾 | 传入原预览请求 `draft`、`previewHash` 和 `requestId`，返回订单 ID 列表 |
| `POST /orders` | 投顾 | 创建待处理单，字段见 `CreateTradeOrderRequest`。差错单通过重发接口创建 |
| `GET /orders` | 双角色 | 按编号、来源、账户、组合、状态和时间分页查询订单 |
| `GET /orders/{id}` | 双角色 | 查询订单及明细 |
| `GET /orders/{id}/logs` | 双角色 | 分页查询操作记录 |
| `POST /orders/{id}/decision` | 交易员 | 传入模拟场景 `scenario` 或驳回原因 `rejection`，两者择一 |
| `GET /settlements` | 双角色 | 按 `account`、`outcome`、`kind`、`fund` 或 `category` 分页查询交割 |
| `GET /settlements/{id}` | 双角色 | 查询单笔交割 |
| `GET /corrections/failed` | 双角色 | 按 `account`、`category`、`state` 筛选失败项 |
| `GET /corrections/{settlementId}/alternatives` | 双角色 | 查询同类替代基金 |
| `POST /corrections` | 投顾 | 传入原失败交割 ID `settlement` 和替代基金代码 `target`，返回新订单 ID |
| `GET /corrections` | 双角色 | 按 `account` 和 `status` 分页查询重发历史 |
| `GET /corrections/{settlementId}` | 双角色 | 按原交割编号查询重发关系 |

执行场景为 `SUCCESS`、`FAIL`、`PARTIAL` 或 `TIMEOUT`，只有多明细单支持部分成功。驳回原因去除首尾空白后为 1 至 200 个字符。模拟超时、重复决策、预览过期及幂等内容冲突返回业务错误，前端可重新读取订单或预览。

完整字段类型及校验可参照开发环境的 [Swagger UI](http://127.0.0.1:8080/swagger-ui/index.html) 和[前端 API 定义](../../frontend/src/api)。
