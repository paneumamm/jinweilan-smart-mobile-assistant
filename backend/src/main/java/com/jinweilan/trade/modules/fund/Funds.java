package com.jinweilan.trade.modules.fund;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** 基金标的与分类查询。 */
@Service
public class Funds {
    private final JdbcTemplate db;
    public Funds(JdbcTemplate db) { this.db=db; }

    public List<Fund> list() {
        return db.query("SELECT code,name,category FROM fund ORDER BY code",
                (rs, i) -> new Fund(rs.getString("code"), rs.getString("name"), rs.getString("category")));
    }
}
