package com.jinweilan.trade.modules.fund.service;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static com.jinweilan.trade.common.Conflict.require;

@Service
public class FundNavImport {
    public record Row(@NotBlank @Size(max=16) String code, @NotNull LocalDate date,
                      @NotNull @Positive @Digits(integer=8, fraction=4) BigDecimal value) {}
    public record Batch(@NotEmpty @Size(max=2000) List<@Valid @NotNull Row> rows, boolean overwrite) {}
    public record Result(int added, int changed, int unchanged) {}

    private final JdbcTemplate db;
    public FundNavImport(JdbcTemplate db) { this.db = db; }

    @Transactional
    public Result apply(Batch batch) {
        var groups = new TreeMap<String, TreeMap<LocalDate, BigDecimal>>();
        for (Row row : batch.rows()) {
            require(row.date().getYear() >= 1000 && row.date().getYear() <= 9999, "净值日期超出范围");
            var values = groups.computeIfAbsent(row.code(), k -> new TreeMap<>());
            require(values.put(row.date(), row.value()) == null, row.code() + " " + row.date() + " 重复");
        }
        int added = 0, changed = 0, unchanged = 0;
        // 按代码锁定基金，防止并发导入导致最新日期回退。
        for (var group : groups.entrySet()) {
            String code = group.getKey();
            var incoming = group.getValue();
            var current = db.queryForList("SELECT code,net_value_date,net_value FROM fund WHERE code=? FOR UPDATE", code);
            require(!current.isEmpty() && code.equals(current.getFirst().get("code")), "未知基金代码 " + code);
            var fund = current.getFirst();
            var date = (java.sql.Date) fund.get("net_value_date");
            LocalDate latest = date == null ? null : date.toLocalDate();
            var known = new HashMap<LocalDate, BigDecimal>();
            db.query("SELECT nav_date,net_value FROM fund_nav_history WHERE fund_code=? AND nav_date BETWEEN ? AND ? FOR UPDATE",
                    rs -> { known.put(rs.getObject(1, LocalDate.class), rs.getBigDecimal(2)); },
                    code, incoming.firstKey(), incoming.lastKey());
            if (latest != null) known.put(latest, (BigDecimal) fund.get("net_value"));
            for (var entry : incoming.entrySet()) {
                var old = known.get(entry.getKey());
                if (old == null) added++;
                else if (old.compareTo(entry.getValue()) == 0) unchanged++;
                else {
                    require(batch.overwrite(), code + " " + entry.getKey() + " 已有净值 " + old + "，请核对后选择覆盖");
                    changed++;
                }
            }
            if (latest == null || !latest.isAfter(incoming.lastKey())) {
                if (latest != null) incoming.putIfAbsent(latest, known.get(latest));
                var newest = incoming.pollLastEntry();
                db.update("UPDATE fund SET net_value_date=?,net_value=? WHERE code=?",
                        newest.getKey(), newest.getValue(), code);
            }
            if (!incoming.isEmpty()) {
                db.batchUpdate("""
                        INSERT INTO fund_nav_history(fund_code,nav_date,net_value) VALUES (?,?,?)
                        ON DUPLICATE KEY UPDATE net_value=VALUES(net_value)
                        """, incoming.entrySet(), 250, (ps, entry) -> {
                    ps.setString(1, code);
                    ps.setObject(2, entry.getKey());
                    ps.setBigDecimal(3, entry.getValue());
                });
            }
        }
        return new Result(added, changed, unchanged);
    }
}
