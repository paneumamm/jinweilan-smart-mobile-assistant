# 四人协作规范

|成员|维护范围|开发分支|阶段日志|
|---|---|---|---|
|A|[交易单管理](../modules/TRADE_ORDER.md)|feature/trade-order|[记录](logs/trade-order/)|
|B|[组合调仓](../modules/PORTFOLIO_REBALANCE.md)|feature/portfolio-rebalance|[记录](logs/portfolio-rebalance/)|
|C|[账户调仓](../modules/ACCOUNT_REBALANCE.md)|feature/account-rebalance|[记录](logs/account-rebalance/)|
|D|[交割单管理](../modules/SETTLEMENT.md)|feature/settlement-correction|[记录](logs/settlement-correction/)|
|D|[差错处理](../modules/CORRECTION.md)|feature/settlement-correction|[记录](logs/settlement-correction/)|

A 同时负责总体架构、系统集成及 [基础设施记录](logs/infrastructure/)。D 在同一分支维护两个模块。分工表示当前维护责任，历史作者按原记录保留。

## 分支与合并

```text
main
└── develop
    ├── feature/trade-order
    ├── feature/portfolio-rebalance
    ├── feature/account-rebalance
    └── feature/settlement-correction
```

1. main 保存稳定基线。开发前检查 git status -sb 和 git remote -v。工作区干净后切换到本人功能分支，合入最新 develop。未配置远程时这些分支仅在本机可见。
2. 例如 B 执行 git switch feature/portfolio-rebalance，再执行 git merge develop。仅暂存本次相关文件，核对 git diff --cached。禁止用强制重置覆盖他人工作。
3. 接口、表结构和共享文件先协调。B、C 共用 Plans 与 Allocation，A、D 共用决策链路。五个页面共用 Trading.vue，改动需注明路由和影响范围。Flyway 版本由 A 协调。
4. 成员提供变更说明、测试结果和遗留问题。A 在 develop 合入功能分支，复查权限、两类调仓、交割去重及失败重发。按 [环境说明](ENVIRONMENT.md) 跑后端验证，前端执行 npm.cmd ci 和 npm.cmd run build。
5. 联调通过并确认稳定后由 A 将 develop 合入 main。不得从功能分支直接合入 main。未经授权不推送、不改写共享历史。

## 文档维护

模块负责人维护对应设计与阶段日志。共享接口、数据库、总体架构分别以 [接口契约](../api/API_CONTRACT.md)、[数据库设计](../architecture/DATABASE.md)、[架构](../architecture/ARCHITECTURE.md) 为准。A 汇总 [进度](PROGRESS.md) 和 [任务](TASKS.md)。

新日志按 logs/模块/YYYY-MM-DD-主题.md 保存，记录任务、实际改动、验证、问题和下一步。原三份跨模块日志保留在 logs 根目录。Markdown 改动在文末追加实际修改者签名与本地时间（含时区），保留已有署名。

> 修改者签名：Pan　|　修改时间：2026-12-18 09:49:28 +08:00
