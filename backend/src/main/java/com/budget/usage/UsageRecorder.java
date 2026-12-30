package com.budget.usage;

import lombok.extern.slf4j.Slf4j;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Writes the usage lines. Each line holds only the kind of action and the time. */
@Slf4j
public class UsageRecorder {

    private static final Duration REPEAT_WINDOW = Duration.ofSeconds(10);
    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

    private final Clock clock;

    /** Item id to the last time its planned amount was saved. */
    private final Map<Long, Instant> plannedAmountSaves = new HashMap<>();

    public UsageRecorder(Clock clock) {
        this.clock = clock;
    }

    /** Takes the notes of one request. */
    public synchronized void record(List<UsageNotes.Note> notes) {
        if (notes.isEmpty()) {
            return;
        }
        Instant now = clock.instant();
        plannedAmountSaves.values().removeIf(last -> Duration.between(last, now).compareTo(REPEAT_WINDOW) > 0);

        Set<UsageAction> actions = new LinkedHashSet<>();
        for (UsageNotes.Note note : notes) {
            // Saving one item's planned amount again within the window is part of the same edit
            if (note.action() == UsageAction.ITEM_PLANNED_AMOUNT_CHANGED && note.repeatKey() != null
                    && plannedAmountSaves.put(note.repeatKey(), now) != null) {
                continue;
            }
            actions.add(note.action());
        }

        String at = TIME.format(now);
        actions.forEach(action -> log.info("BUDGET_USAGE v1 at={} action={}", at, action.name()));
    }
}
