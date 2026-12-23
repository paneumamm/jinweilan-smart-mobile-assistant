# Phase 6 正式集成与 PR 审查

本次按负责人授权提交并推送 A 的 Phase6 成果（1737327）；PR #8 合入 develop（362155d），独立 MySQL 124/124 与前端构建通过。B 的 PR #6 已在 develop。D 的 PR #9 已将原分支历史正式集成（0bc7309），保留 Phase5 已验证的回执唯一入账、账户→订单锁序及全部成员文档。

PR #7 基于 C aa6db44，合入 0bc7309 后解决 7 个冲突：权限配置并集、账户调仓专用页面路由并保留其他独立页面、5 个公共文档保留双方记录及签名（API 总述采用最新已分页口径）。C 的预览、数据查询、权限、校验、页面与测试均保留。

合并候选版本使用全新隔离 MySQL 8.4，Flyway V1–V7，Maven verify 145 项通过，0 失败、0 错误、0 跳过；npm ci 与 npm run build 通过。此前同生产代码的模拟合并真实 HTTP 五模块闭环通过。合并候选无未解决冲突、git diff 检查通过。PR #7 正式合并后还将按最终 develop 复跑并核对四条功能分支祖先关系。Phase7 页面人工验收等边界仍保留。

> 修改者签名：Pan　|　修改时间：2026-12-23 19:41:43 +08:00

## 正式合并后全量回归结果

PR #6（B，0b78372）、PR #8（A，362155d）、PR #9（D，0bc7309）、PR #7（C，9a5cb52）均已通过 GitHub 正式合并。Git merge-base 验证四个远程功能分支均为 develop@9a5cb52 的祖先，main 保持 c070e57。

最终验证以实际远程 develop 9a5cb52 为基线，在独立工作区及全新隔离 MySQL 8.4 数据库执行 Flyway V1–V7、Maven clean verify，145 项通过，0 失败、0 错误、0 跳过。Phase6FullChainIntegrationTest 两项及 TradeOrderDeadlockRegressionTest 十项均通过。npm ci 和 npm run build 通过（1702模块）。

同一版本实际 HTTP 复测成功：标准组合调仓及重放、双角色权限401/403、驳回、部分成功、失败腿替代重发成功且重复重发409、账户103预览及建仓、操作历史、手动组合预览/确认及重放、逐笔执行和资产守恒。所有临时数据库和服务已清理，开发库未进行写入式验收。证据目录 .local/phase6-formal-merge/ 下 final-verify.log、final-build.log、final-http.log、final-api.log。

Phase6 正式合并与全量回归已完成；完整浏览器五页面人工验收、真实外部网关、异步回执/冲正和容量压测保持既有边界。阶段成果待负责人最终验收，Phase7 不在本次任务范围。

> 修改者签名：Pan　|　修改时间：2026-12-23 19:45:52 +08:00
