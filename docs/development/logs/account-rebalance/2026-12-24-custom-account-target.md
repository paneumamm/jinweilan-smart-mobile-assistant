# 2026-12-24 自定义账户调仓

- 基线：feature/trade-order@a77f414；因原仓库位于当前写入授权外的 E 盘，使用独立源码副本，生成可应用于基线的补丁；未提交、推送或修改原数据库。
- 页面路径：投顾 → 账户调仓 → 自定义账户调仓 → 调整基金与目标权重 → 预览 → 确认生成交易单 → 交易员执行。
- 复用 Allocation、AccountRebalancePreviewService、FundTradeValidator、TradeOrderCommandService 和交割/差错流程；仅新增自定义目标快照及独立 API，不改变标准组合。
- 自定义目标属于一次计划；历史仍保留目标，不作为客户的永久配置。后续可回到标准组合。
- 新增 CustomAccountRebalanceTest 四项，覆盖受限基金替换、成功入账及其他账户隔离、重复请求、角色与权重校验、过期预览和失败入账保护。
- 验证结果见 TEST_REPORT.md。未进行原仓库正式合并、真实外部交易及人工验收。
> 修改者签名：Codex（受用户委托）　|　修改时间：2026-12-24 12:11:40 +08:00
