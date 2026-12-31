package com.budget.integration;

import com.budget.BudgetApplication;
import com.budget.dto.SavingsAccountDTO;
import com.budget.service.SavingsAccountService;
import liquibase.integration.spring.SpringLiquibase;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** External savings accounts, AC-1: accounts that existed before migration 023. */
class ExternalAccountsMigrationTest {

    private static void migrate(DriverManagerDataSource dataSource, String changelog) throws Exception {
        SpringLiquibase liquibase = new SpringLiquibase();
        liquibase.setDataSource(dataSource);
        liquibase.setChangeLog(changelog);
        liquibase.setResourceLoader(new DefaultResourceLoader());
        liquibase.afterPropertiesSet();
    }

    @Test
    void ac1_existingAccountsBecomeNotExternalAndThePoolIsUnchanged() throws Exception {
        // Without DATABASE_TO_LOWER, so that Liquibase can find its own table on the second run.
        String url = "jdbc:h2:mem:external-upgrade;MODE=PostgreSQL;NON_KEYWORDS=YEAR,MONTH,VALUE;DB_CLOSE_DELAY=-1";
        var dataSource = new DriverManagerDataSource(url, "sa", "");
        var jdbc = new JdbcTemplate(dataSource);
        // Migrations 001 to 021 predate the External column.
        migrate(dataSource, "classpath:db/changelog-before-sign-in.yaml");
        jdbc.update("insert into savings_account (name, balance, is_active) values ('Savings', 30000.00, true)");
        jdbc.update("insert into savings_account (name, balance, is_active) values ('401k', 80000.00, true)");
        jdbc.update("insert into savings_account (name, balance, is_active) values ('Old', 7.00, false)");
        String rows = "select id, name, balance, is_active from savings_account order by id";
        List<Map<String, Object>> before = jdbc.queryForList(rows);

        migrate(dataSource, "classpath:db/changelog/db.changelog-master.yaml");

        assertThat(jdbc.queryForList(rows)).isEqualTo(before).hasSize(3);
        assertThat(jdbc.queryForList("select is_external from savings_account", Boolean.class))
                .containsExactly(false, false, false);

        // The real application's pool sum and account list over the upgraded data.
        try (ConfigurableApplicationContext app = new SpringApplicationBuilder(BudgetApplication.class)
                .run("--spring.profiles.active=test", "--server.port=0", "--spring.liquibase.enabled=false",
                        "--spring.datasource.url=" + url)) {
            SavingsAccountService service = app.getBean(SavingsAccountService.class);
            assertThat(service.getTotalPoolBalance()).isEqualByComparingTo("110000.00");
            assertThat(service.getAllAccounts()).extracting(SavingsAccountDTO::getIsExternal)
                    .containsExactly(false, false);
        }
    }
}
