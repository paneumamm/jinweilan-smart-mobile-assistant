package com.jinweilan.trade.modules.system;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import static com.jinweilan.trade.common.Conflict.require;

@Component
@Profile("dev & !prod")
public class DemoData implements ApplicationRunner {
    private final JdbcTemplate db;
    public DemoData(JdbcTemplate db) { this.db = db; }

    @Transactional
    public void run(ApplicationArguments args) {
        String advisor = System.getenv("DEMO_ADVISOR");
        String trader = System.getenv("DEMO_TRADER");
        if (advisor == null || trader == null || advisor.length() < 12 || trader.length() < 12) return;
        if (db.queryForObject("SELECT COUNT(*) FROM sys_user", Integer.class) == 0 &&
            db.queryForObject("SELECT COUNT(*) FROM fund", Integer.class) == 0) {
            new ResourceDatabasePopulator(new ClassPathResource("demo.sql")).execute(db.getDataSource());
            create("advisor", advisor);
            create("trader", trader);
        }
        // 已在运行的教学库也要获得 Phase 2 基金字段和新增的暂停/停用状态样例；upsert 可重复执行。
        new ResourceDatabasePopulator(new ClassPathResource("fund-catalog.sql"),
                new ClassPathResource("demo-nav-history.sql")).execute(db.getDataSource());
    }

    @Transactional
    public void reset(long latestOrderId) {
        // 与制单、交割共用账户锁顺序。确认后若出现新单，要求重新核对工作台。
        db.queryForList("SELECT id FROM wealth_account ORDER BY id FOR UPDATE", Integer.class);
        long current = db.queryForObject("SELECT COALESCE(MAX(id), 0) FROM trade_order", Long.class);
        require(current == latestOrderId, "交易单已变化，请刷新工作台后重新确认");
        // 使用事务内的 DELETE，保留自增编号，防止旧链接指向新单。
        new ResourceDatabasePopulator(new ClassPathResource("reset-demo.sql"),
                new ClassPathResource("demo.sql"), new ClassPathResource("demo-nav-history.sql"))
                .execute(db.getDataSource());
    }

    private void create(String name, String password) {
        db.update("INSERT INTO sys_role(role_code) VALUES (?)", name);
        db.update("INSERT INTO sys_user(username,password_hash) VALUES (?,?)",
                name, new BCryptPasswordEncoder().encode(password));
        db.update("""
            INSERT INTO sys_user_role SELECT u.id,r.id FROM sys_user u JOIN sys_role r
            ON r.role_code=u.username WHERE u.username=?
            """, name);
    }
}
