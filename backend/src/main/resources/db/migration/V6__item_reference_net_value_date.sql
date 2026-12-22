-- 明细保存参考净值对应的业务日期快照。既有历史明细无法确认当时的净值日期，
-- 保留 NULL，由查询接口返回 null、页面显示“未知”，不追溯使用当前基金净值日期。
ALTER TABLE trade_item
    ADD COLUMN reference_net_value_date DATE NULL AFTER reference_net_value;
