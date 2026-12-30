package com.budget.integration;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.budget.usage.UsageInterceptor;
import com.budget.usage.UsageRecorder;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** AC-6 and AC-8. Runs in local mode, like the other existing tests. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class UsageCoverageAndLocalModeTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping mapping;

    @Test
    void ac6_localModeWritesTheLineToo() throws Exception {
        Logger logger = (Logger) LoggerFactory.getLogger(UsageRecorder.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            mvc.perform(post("/api/transactions").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"type\":\"EXPENSE\",\"transactionDate\":\"2040-01-05\","
                                    + "\"merchant\":\"Shop\",\"amount\":1.00}"))
                    .andExpect(status().isOk());

            assertThat(appender.list).singleElement()
                    .extracting(ILoggingEvent::getFormattedMessage).asString()
                    .matches("BUDGET_USAGE v1 at=\\S+ action=TRANSACTION_ADDED");
        } finally {
            logger.detachAppender(appender);
        }
    }

    @Test
    void ac8_tableMatchesTheRegisteredChangeHandlers() {
        Set<String> handlers = new TreeSet<>();
        for (RequestMappingInfo info : mapping.getHandlerMethods().keySet()) {
            for (String pattern : info.getPathPatternsCondition().getPatternValues()) {
                if (!pattern.startsWith("/api/")) {
                    continue;
                }
                Set<RequestMethod> methods = info.getMethodsCondition().getMethods();
                // A mapping with no method accepts every method, including the changing ones
                assertThat(methods).as("methods of %s", pattern).isNotEmpty();
                for (RequestMethod method : methods) {
                    if (method == RequestMethod.POST || method == RequestMethod.PUT
                            || method == RequestMethod.PATCH || method == RequestMethod.DELETE) {
                        handlers.add(method.name() + " " + pattern);
                    }
                }
            }
        }

        assertThat(handlers).isNotEmpty();
        assertThat(new TreeSet<>(UsageInterceptor.ACTIONS.keySet())).isEqualTo(handlers);
    }
}
