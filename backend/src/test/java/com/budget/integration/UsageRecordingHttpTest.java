package com.budget.integration;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.budget.integration.SignInTestSupport.Browser;
import com.budget.usage.UsageRecorder;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.context.ConfigurableApplicationContext;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

/** A real server and a real sign-in: the error handling of the container is part of what is tested. */
class UsageRecordingHttpTest {

    private static ConfigurableApplicationContext ctx;

    @BeforeAll
    static void startApp() {
        SignInTestSupport.blockOutsideHttps();
        ctx = SignInTestSupport.start("usage-http", SignInTestSupport.TWO_PEOPLE);
    }

    @AfterAll
    static void stopApp() {
        if (ctx != null) {
            ctx.close();
        }
        SignInTestSupport.unblockOutsideHttps();
    }

    private static String transaction(String merchant) {
        return "{\"type\":\"EXPENSE\",\"transactionDate\":\"2040-01-05\",\"merchant\":\"" + merchant
                + "\",\"amount\":1.00}";
    }

    @Test
    void ac1_ac4_onlyTheSuccessfulRequestIsRecorded() throws InterruptedException {
        Logger logger = (Logger) LoggerFactory.getLogger(UsageRecorder.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.list = new CopyOnWriteArrayList<>();
        appender.start();
        logger.addAppender(appender);
        try {
            Browser signedOut = new Browser(ctx);
            assertThat(signedOut.write("POST", "/api/transactions", transaction("a")).status()).isEqualTo(401);

            Browser browser = new Browser(ctx).signedIn("alex@example.com");
            assertThat(browser.write("POST", "/api/transactions", transaction("x".repeat(2000))).status())
                    .isGreaterThanOrEqualTo(400);
            assertThat(browser.write("POST", "/api/transactions", transaction("ok")).status()).isEqualTo(200);

            // The line may be written just after the response arrives
            for (int i = 0; i < 100 && appender.list.isEmpty(); i++) {
                Thread.sleep(50);
            }
            Thread.sleep(300);
            List<String> lines = appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
            assertThat(lines).singleElement().asString().endsWith(" action=TRANSACTION_ADDED");
        } finally {
            logger.detachAppender(appender);
        }
    }
}
