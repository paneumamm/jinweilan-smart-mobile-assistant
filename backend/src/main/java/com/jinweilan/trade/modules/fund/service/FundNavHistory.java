package com.jinweilan.trade.modules.fund.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class FundNavHistory {
    public record Point(LocalDate date, BigDecimal value) {}

    private final JdbcTemplate db;

    public FundNavHistory(JdbcTemplate db) {
        this.db = db;
    }

    public record Quote(LocalDate date, BigDecimal value, BigDecimal daily, BigDecimal total) {}

    private static BigDecimal change(BigDecimal value, BigDecimal base) {
        return base == null ? null : value.subtract(base).movePointRight(2)
                .divide(base, 2, RoundingMode.HALF_UP);
    }

    public List<Quote> range(String code, LocalDate start, LocalDate end) {
        // 区间前最近一笔只用于计算首日涨跌，不计入区间基准。
        var points = db.query("""
                (SELECT nav_date, net_value FROM fund_nav_history
                 WHERE fund_code=? AND nav_date < ? ORDER BY nav_date DESC LIMIT 1)
                UNION ALL
                SELECT nav_date, net_value FROM fund_nav_history
                 WHERE fund_code=? AND nav_date BETWEEN ? AND ?
                UNION ALL
                SELECT net_value_date, net_value FROM fund
                 WHERE code=? AND net_value_date BETWEEN ? AND ?
                ORDER BY nav_date
                """, (rs, i) -> new Point(rs.getObject(1, LocalDate.class), rs.getBigDecimal(2)),
                code, start, code, start, end, code, start, end);
        var quotes = new ArrayList<Quote>();
        BigDecimal previous = null, first = null;
        for (var point : points) {
            if (!point.date().isBefore(start)) {
                if (first == null) first = point.value();
                quotes.add(new Quote(point.date(), point.value(),
                        change(point.value(), previous), change(point.value(), first)));
            }
            previous = point.value();
        }
        return quotes;
    }

    public List<Map<String, Object>> catalog() {
        return catalog(null);
    }

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public List<Map<String, Object>> catalog(LocalDate dateFilter) {
        var funds = dateFilter == null ? db.queryForList("SELECT * FROM fund ORDER BY code")
                : db.queryForList("""
                    SELECT f.code, f.name, f.category, f.risk_level, f.subscription_status,
                           f.redemption_status, f.status, COALESCE(h.net_value, f.net_value) net_value,
                           COALESCE(h.nav_date, f.net_value_date) net_value_date
                    FROM fund f LEFT JOIN fund_nav_history h ON h.fund_code=f.code AND h.nav_date=?
                    WHERE h.nav_date IS NOT NULL OR f.net_value_date=? ORDER BY f.code
                    """, dateFilter, dateFilter);
        Map<String, List<Point>> history = new HashMap<>();
        db.query("""
                SELECT fund_code, nav_date, net_value FROM (
                    SELECT h.*, ROW_NUMBER() OVER (
                        PARTITION BY h.fund_code ORDER BY h.nav_date DESC
                    ) AS position_no
                    FROM fund_nav_history h JOIN fund f ON f.code = h.fund_code
                    WHERE h.nav_date < COALESCE(?, f.net_value_date)
                ) ranked WHERE position_no <= 6 ORDER BY fund_code, nav_date
                """, rs -> {
            var points = history.computeIfAbsent(rs.getString("fund_code"), key -> new ArrayList<>());
            points.add(new Point(rs.getObject("nav_date", LocalDate.class), rs.getBigDecimal("net_value")));
        }, dateFilter);
        for (var fund : funds) {
            var points = history.getOrDefault(fund.get("code"), new ArrayList<>());
            var date = (java.sql.Date) fund.get("net_value_date");
            var current = (BigDecimal) fund.get("net_value");
            BigDecimal change = null;
            if (date != null && current != null) {
                if (!points.isEmpty()) {
                    BigDecimal previous = points.getLast().value();
                    change = change(current, previous);
                }
                points.add(new Point(date.toLocalDate(), current));
            }
            fund.put("navHistory", points);
            fund.put("dailyChangePct", change);
        }
        return funds;
    }
}
