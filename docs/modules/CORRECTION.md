# 差错处理

成员 D · `feature/settlement-correction` · [开发日志](../development/logs/settlement-correction/)

## 需求与流程

投顾筛选失败交割，替换同类基金，保留原始失败结果并追踪新单。

校验失败交割与替代基金 → 锁定账户 → 检查后续调仓 → 生成 CORRECTION 待处理单 → 关联原交割 → 交交易员复核。

## 代码与接口

前端 `/correction` 由 Trading.vue 展示，GET /api/workspace 提供快照。后端模块路径相对 [模块根目录](../../backend/src/main/java/com/jinweilan/trade/modules/)。

correction/Corrections 依赖 account/Accounts、order/Orders，读取基金类别、交割与原指令。

POST /api/corrections 传 settlement、target，返回新单号。correction_record 限制每笔失败交割仅重发一次。 详见[接口契约](../api/API_CONTRACT.md)。

## 当前进展

P1-08 已验证 104 的失败明细替换为 F06 后成功。再次失败的链路上限待确认（I02）。 [验收记录](../testing/TEST_REPORT.md)

> 修改者签名：Pan　|　修改时间：2026-12-18 09:49:28 +08:00
