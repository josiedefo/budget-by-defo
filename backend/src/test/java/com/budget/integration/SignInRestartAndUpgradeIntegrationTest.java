package com.budget.integration;

import com.budget.integration.SignInTestSupport.Browser;
import liquibase.integration.spring.SpringLiquibase;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;

import static com.budget.integration.SignInTestSupport.TWO_PEOPLE;
import static org.assertj.core.api.Assertions.assertThat;

/** Household sign-in: AC-13, AC-16 (server restarts) and AC-28 (upgrade leaves data alone). */
class SignInRestartAndUpgradeIntegrationTest {

    @BeforeAll
    static void block() {
        SignInTestSupport.blockOutsideHttps();
    }

    @AfterAll
    static void unblock() {
        SignInTestSupport.unblockOutsideHttps();
    }

    /** The restarted app skips Liquibase: the first run has already migrated this database. */
    private static ConfigurableApplicationContext restart(String db, String allowed) {
        return SignInTestSupport.start(db, allowed, "spring.liquibase.enabled=false");
    }

    @Test
    void ac13_signedInDeviceStaysSignedInAfterRestart() {
        Browser alex;
        try (var first = SignInTestSupport.start("signin-restart", TWO_PEOPLE)) {
            alex = new Browser(first).signedIn("alex@example.com");
        }
        try (var second = restart("signin-restart", TWO_PEOPLE)) {
            alex.port = SignInTestSupport.port(second);
            assertThat(alex.get("/api/savings/accounts").status()).isEqualTo(200);
        }
    }

    @Test
    void ac16_personRemovedFromTheListIsRefusedAndTheirSessionDeleted() {
        Browser alex;
        Browser sam;
        Browser samSecondDevice;
        try (var first = SignInTestSupport.start("signin-removal", TWO_PEOPLE)) {
            alex = new Browser(first).signedIn("alex@example.com");
            sam = new Browser(first).signedIn("sam@example.com");
            samSecondDevice = new Browser(first).signedIn("sam@example.com");
        }
        try (var second = restart("signin-removal", "alex@example.com")) {
            alex.port = sam.port = samSecondDevice.port = SignInTestSupport.port(second);
            assertThat(SignInTestSupport.count(second, "spring_session")).isEqualTo(3);

            assertThat(sam.get("/api/savings/accounts").status()).isEqualTo(401);
            assertThat(SignInTestSupport.count(second, "spring_session")).isEqualTo(2);

            // The status check, which the app makes first, also treats a removed person as signed out.
            var status = samSecondDevice.get("/api/auth/status");
            assertThat(new ObjectMapper().readTree(status.body()).get("signedIn").asBoolean()).isFalse();
            assertThat(samSecondDevice.cookies).doesNotContainKey(SignInTestSupport.SESSION_COOKIE);
            assertThat(SignInTestSupport.count(second, "spring_session")).isEqualTo(1);

            assertThat(alex.get("/api/savings/accounts").status()).isEqualTo(200);
        }
    }

    private static void migrate(DriverManagerDataSource dataSource, String changelog) throws Exception {
        SpringLiquibase liquibase = new SpringLiquibase();
        liquibase.setDataSource(dataSource);
        liquibase.setChangeLog(changelog);
        liquibase.setResourceLoader(new DefaultResourceLoader());
        liquibase.afterPropertiesSet();
    }

    @Test
    void ac28_upgradeOnlyAddsTheSessionTablesAndLeavesDataUnchanged() throws Exception {
        // Without DATABASE_TO_LOWER, so that Liquibase can find its own table on the second run.
        var dataSource = new DriverManagerDataSource(
                "jdbc:h2:mem:signin-upgrade;MODE=PostgreSQL;NON_KEYWORDS=YEAR,MONTH,VALUE;DB_CLOSE_DELAY=-1",
                "sa", "");
        var jdbc = new JdbcTemplate(dataSource);
        migrate(dataSource, "classpath:db/changelog-before-sign-in.yaml");
        jdbc.update("insert into budget (year, month, created_at) values (2031, 4, current_timestamp)");

        String columns = "select table_name, column_name, data_type from information_schema.columns "
                + "where lower(table_schema) = 'public' and lower(table_name) not like 'spring_session%' "
                + "and lower(table_name) not like 'databasechangelog%' order by 1, 2";
        List<Map<String, Object>> schemaBefore = jdbc.queryForList(columns);
        List<Map<String, Object>> dataBefore = jdbc.queryForList("select * from budget");

        migrate(dataSource, "classpath:db/changelog/db.changelog-master.yaml");

        // The master changelog also holds the later External accounts column (023). Exactly that one column is set
        // aside, and it must be there; any other difference still fails.
        List<Map<String, Object>> schemaAfter = new java.util.ArrayList<>(jdbc.queryForList(columns));
        assertThat(schemaAfter.removeIf(column -> "SAVINGS_ACCOUNT".equalsIgnoreCase((String) column.get("table_name"))
                && "IS_EXTERNAL".equalsIgnoreCase((String) column.get("column_name")))).isTrue();
        // Likewise the two new net worth tables (024): exactly these columns, both tables empty.
        List<String> netWorthColumns = schemaAfter.stream()
                .filter(c -> ((String) c.get("table_name")).toUpperCase().startsWith("NET_WORTH_"))
                .map(c -> (c.get("table_name") + "." + c.get("column_name")).toUpperCase())
                .toList();
        assertThat(netWorthColumns).containsExactlyInAnyOrder("NET_WORTH_ITEM.ID", "NET_WORTH_ITEM.NAME",
                "NET_WORTH_ITEM.IS_OWED", "NET_WORTH_ITEM.CREATED_AT", "NET_WORTH_VALUE.ID",
                "NET_WORTH_VALUE.ITEM_ID", "NET_WORTH_VALUE.VALUE_DATE", "NET_WORTH_VALUE.AMOUNT");
        schemaAfter.removeIf(c -> "NET_WORTH_ITEM".equalsIgnoreCase((String) c.get("table_name"))
                || "NET_WORTH_VALUE".equalsIgnoreCase((String) c.get("table_name")));
        assertThat(jdbc.queryForObject("select count(*) from net_worth_item", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from net_worth_value", Integer.class)).isZero();
        assertThat(schemaAfter).isEqualTo(schemaBefore).isNotEmpty();
        assertThat(jdbc.queryForList("select * from budget")).isEqualTo(dataBefore).hasSize(1);
        assertThat(jdbc.queryForObject("select count(*) from spring_session", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from spring_session_attributes", Integer.class)).isZero();
    }
}
