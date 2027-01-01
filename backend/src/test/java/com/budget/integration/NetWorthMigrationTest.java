package com.budget.integration;

import liquibase.integration.spring.SpringLiquibase;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * AC-37: migration 024 on a database that holds data. H2 only: PostgreSQL is not covered here.
 */
class NetWorthMigrationTest {

    private static void migrate(DriverManagerDataSource dataSource, String changelog) throws Exception {
        SpringLiquibase liquibase = new SpringLiquibase();
        liquibase.setDataSource(dataSource);
        liquibase.setChangeLog(changelog);
        liquibase.setResourceLoader(new DefaultResourceLoader());
        liquibase.afterPropertiesSet();
    }

    @Test
    void ac37_bothTablesAreAddedEmptyAndExistingDataIsUnchanged() throws Exception {
        var dataSource = new DriverManagerDataSource(
                "jdbc:h2:mem:net-worth-upgrade;MODE=PostgreSQL;NON_KEYWORDS=YEAR,MONTH,VALUE;DB_CLOSE_DELAY=-1",
                "sa", "");
        var jdbc = new JdbcTemplate(dataSource);
        // Up to 021; the rest, 022 to 024, then runs over the data
        migrate(dataSource, "classpath:db/changelog-before-sign-in.yaml");
        jdbc.update("insert into budget (year, month, created_at) values (2031, 4, current_timestamp)");
        jdbc.update("insert into savings_account (name, balance, is_active) values ('Bank', 123.45, true)");
        String budgets = "select * from budget";
        String accounts = "select id, name, balance, is_active from savings_account";
        List<Map<String, Object>> budgetsBefore = jdbc.queryForList(budgets);
        List<Map<String, Object>> accountsBefore = jdbc.queryForList(accounts);

        migrate(dataSource, "classpath:db/changelog/db.changelog-master.yaml");

        assertThat(jdbc.queryForList(budgets)).isEqualTo(budgetsBefore).hasSize(1);
        assertThat(jdbc.queryForList(accounts)).isEqualTo(accountsBefore).hasSize(1);
        assertThat(jdbc.queryForObject("select count(*) from net_worth_item", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from net_worth_value", Integer.class)).isZero();

        // Defaults, precision, the unique constraint and the cascade
        jdbc.update("insert into net_worth_item (name) values ('Home')");
        Map<String, Object> item = jdbc.queryForMap("select * from net_worth_item");
        assertThat(item.get("IS_OWED")).isEqualTo(false);
        assertThat(item.get("CREATED_AT")).isNotNull();
        Long id = ((Number) item.get("ID")).longValue();
        String insert = "insert into net_worth_value (item_id, value_date, amount) values (?, date '2031-01-05', ?)";
        jdbc.update(insert, id, new java.math.BigDecimal("9999999999.99"));
        assertThatThrownBy(() -> jdbc.update(insert, id, 1)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(insert, id + 1000, 1))
                .isInstanceOf(DataIntegrityViolationException.class);

        jdbc.update("delete from net_worth_item where id = ?", id);

        assertThat(jdbc.queryForObject("select count(*) from net_worth_value", Integer.class)).isZero();
    }
}
