package com.budget.usage;

import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

import java.util.ArrayList;
import java.util.List;

/**
 * Lets services report what an edit changed. The notes are kept on the current request; outside a
 * request nothing happens. Static so that service constructors stay unchanged.
 */
@Slf4j
public final class UsageNotes {

    private static final String ATTRIBUTE = UsageNotes.class.getName() + ".notes";

    /** {@code repeatKey} is used only for the 10-second rule and is never logged. */
    public record Note(UsageAction action, Long repeatKey) {
    }

    private UsageNotes() {
    }

    public static void add(UsageAction action) {
        add(action, null);
    }

    public static void add(UsageAction action, Long repeatKey) {
        RequestAttributes request = RequestContextHolder.getRequestAttributes();
        if (request == null) {
            return;
        }
        @SuppressWarnings("unchecked")
        List<Note> notes = (List<Note>) request.getAttribute(ATTRIBUTE, RequestAttributes.SCOPE_REQUEST);
        if (notes == null) {
            notes = new ArrayList<>();
            request.setAttribute(ATTRIBUTE, notes, RequestAttributes.SCOPE_REQUEST);
        }
        notes.add(new Note(action, repeatKey));
    }

    /** Runs a comparison of old and new values so that a fault in it cannot fail the user's change. */
    public static void quietly(Runnable comparison) {
        try {
            comparison.run();
        } catch (RuntimeException e) {
            log.warn("Usage not recorded: {}", e.getClass().getName());
        }
    }

    @SuppressWarnings("unchecked")
    static List<Note> of(HttpServletRequest request) {
        List<Note> notes = (List<Note>) request.getAttribute(ATTRIBUTE);
        return notes != null ? notes : List.of();
    }
}
