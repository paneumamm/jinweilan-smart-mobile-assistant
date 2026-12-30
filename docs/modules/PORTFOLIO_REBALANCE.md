# 组合调仓

组合调仓页支持查询基金池、组合目标和匹配账户。标准制单根据当前组合权重计算交易明细。手动调仓先校验目标权重并生成带 `previewHash` 的预览，投顾确认后复核配置、持仓和账户状态，再保存计划及待处理订单。

标准入口为 `POST /api/plans`，手动预览和确认分别使用 `POST /api/portfolio-plans/preview` 和 `POST /api/portfolio-plans`。交易员可查看组合与计划结果。
