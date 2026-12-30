package com.budget.service;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.budget.usage.UsageAction;
import com.budget.usage.UsageNotes;
import com.budget.usage.UsageRecorder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class UsageRecorderTest {

    private static final Instant START = Instant.parse("2027-01-05T19:04:11.482Z");

    private static final class AdjustableClock extends Clock {
        Instant now = START;
        int reads;

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            reads++;
            return now;
        }
    }

    private final AdjustableClock clock = new AdjustableClock();
    private final UsageRecorder recorder = new UsageRecorder(clock);
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
    private final Logger logger = (Logger) LoggerFactory.getLogger(UsageRecorder.class);

    @BeforeEach
    void capture() {
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void release() {
        logger.detachAppender(appender);
    }

    private List<String> lines() {
        return appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
    }

    private static UsageNotes.Note note(UsageAction action, Long key) {
        return new UsageNotes.Note(action, key);
    }

    private void savePlanned(long itemId, long millisAfterStart) {
        clock.now = START.plusMillis(millisAfterStart);
        recorder.record(List.of(note(UsageAction.ITEM_PLANNED_AMOUNT_CHANGED, itemId)));
    }

    @Test
    void ac2_lineHasExactFormatAtInfo() {
        recorder.record(List.of(note(UsageAction.TRANSACTION_ADDED, null)));

        assertThat(lines()).containsExactly(
                "BUDGET_USAGE v1 at=2027-01-05T19:04:11.482Z action=TRANSACTION_ADDED");
        assertThat(appender.list.get(0).getLevel()).isEqualTo(Level.INFO);
    }

    @Test
    void ac2_timeAlwaysHasThreeMillisecondDigits() {
        clock.now = Instant.parse("2027-01-05T19:04:00Z");
        recorder.record(List.of(note(UsageAction.TRANSACTION_ADDED, null)));
        clock.now = Instant.parse("2027-01-05T19:04:00.100999Z");
        recorder.record(List.of(note(UsageAction.TRANSACTION_ADDED, null)));

        assertThat(lines()).containsExactly(
                "BUDGET_USAGE v1 at=2027-01-05T19:04:00.000Z action=TRANSACTION_ADDED",
                "BUDGET_USAGE v1 at=2027-01-05T19:04:00.100Z action=TRANSACTION_ADDED");
    }

    @Test
    void ac14_twoKindsShareOneClockReading() {
        recorder.record(List.of(note(UsageAction.TRANSACTION_CATEGORIZED, null),
                note(UsageAction.TRANSACTION_AMOUNT_CHANGED, null)));

        assertThat(clock.reads).isEqualTo(1);
        assertThat(lines()).containsExactlyInAnyOrder(
                "BUDGET_USAGE v1 at=2027-01-05T19:04:11.482Z action=TRANSACTION_CATEGORIZED",
                "BUDGET_USAGE v1 at=2027-01-05T19:04:11.482Z action=TRANSACTION_AMOUNT_CHANGED");
    }

    @Test
    void ac15_noNotesRecordsNothing() {
        recorder.record(List.of());

        assertThat(lines()).isEmpty();
    }

    @Test
    void ac20_eachSaveWithinTenSecondsOfThePreviousCountsOnce() {
        savePlanned(1, 0);
        savePlanned(1, 8_000);
        savePlanned(1, 16_000);

        assertThat(lines()).hasSize(1);
    }

    @Test
    void ac21_moreThanTenSecondsApartCountsTwice() {
        savePlanned(1, 0);
        savePlanned(1, 10_001);

        assertThat(lines()).hasSize(2);
    }

    @Test
    void ac21_exactlyTenSecondsApartCountsOnce() {
        savePlanned(1, 0);
        savePlanned(1, 10_000);

        assertThat(lines()).hasSize(1);
    }

    @Test
    void ac22_differentItemsAreCountedSeparately() {
        savePlanned(1, 0);
        savePlanned(2, 1_000);

        assertThat(lines()).hasSize(2);
    }

    @Test
    void ac20_otherRecordedActionsDoNotResetTheRule() {
        savePlanned(1, 0);
        clock.now = START.plusMillis(4_000);
        recorder.record(List.of(note(UsageAction.TRANSACTION_ADDED, null)));
        savePlanned(1, 8_000);

        assertThat(lines()).filteredOn(l -> l.endsWith("ITEM_PLANNED_AMOUNT_CHANGED")).hasSize(1);
    }

    @Test
    void ac20_tenSecondRuleAppliesToPlannedAmountOnly() {
        recorder.record(List.of(note(UsageAction.ITEM_RENAMED, 1L)));
        recorder.record(List.of(note(UsageAction.ITEM_RENAMED, 1L)));

        assertThat(lines()).hasSize(2);
    }

    @Test
    void ac17_suppressedPlannedAmountStillRecordsTheOtherKind() {
        savePlanned(1, 0);
        clock.now = START.plusMillis(1_000);
        recorder.record(List.of(note(UsageAction.ITEM_RENAMED, null),
                note(UsageAction.ITEM_PLANNED_AMOUNT_CHANGED, 1L)));

        assertThat(lines()).hasSize(2);
        assertThat(lines().get(1)).endsWith("action=ITEM_RENAMED");
    }

    @Test
    void ac3_itemIdIsNeverLogged() {
        savePlanned(987_654_321L, 0);

        assertThat(lines()).singleElement().asString().doesNotContain("987654321");
    }

    @Test
    void ac7_quietlySwallowsAFaultInTheComparison() {
        assertThatCode(() -> UsageNotes.quietly(() -> {
            throw new NullPointerException("boom");
        })).doesNotThrowAnyException();
    }

    @Test
    void addOutsideARequestDoesNothing() {
        assertThatCode(() -> UsageNotes.add(UsageAction.TRANSACTION_ADDED)).doesNotThrowAnyException();
        assertThat(lines()).isEmpty();
    }
}
