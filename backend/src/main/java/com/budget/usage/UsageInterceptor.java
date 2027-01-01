package com.budget.usage;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static java.util.Map.entry;

/** Records each successful change once the request, and so its database transaction, has ended. */
@Slf4j
@RequiredArgsConstructor
public class UsageInterceptor implements HandlerInterceptor {

    /** The services report what changed through {@link UsageNotes}. */
    private static final Optional<UsageAction> BY_SERVICE = Optional.empty();

    /** Every handler under /api that changes data needs an entry here. */
    public static final Map<String, Optional<UsageAction>> ACTIONS = Map.ofEntries(
            fixed("POST /api/transactions", UsageAction.TRANSACTION_ADDED),
            entry("PUT /api/transactions/{id}", BY_SERVICE),
            fixed("DELETE /api/transactions/{id}", UsageAction.TRANSACTION_DELETED),
            fixed("DELETE /api/transactions/bulk", UsageAction.TRANSACTIONS_BULK_DELETED),
            fixed("POST /api/transactions/import", UsageAction.TRANSACTIONS_IMPORTED),
            fixed("POST /api/items", UsageAction.ITEM_ADDED),
            entry("PUT /api/items/{id}", BY_SERVICE),
            fixed("DELETE /api/items/{id}", UsageAction.ITEM_DELETED),
            fixed("POST /api/sections", UsageAction.SECTION_ADDED),
            fixed("PUT /api/sections/{id}", UsageAction.SECTION_EDITED),
            fixed("DELETE /api/sections/{id}", UsageAction.SECTION_DELETED),
            fixed("POST /api/budgets", UsageAction.MONTH_CREATED),
            fixed("POST /api/budgets/{year}/{month}/copy", UsageAction.MONTH_COPIED),
            fixed("POST /api/plans", UsageAction.PLAN_CREATED),
            fixed("PUT /api/plans/{id}", UsageAction.PLAN_EDITED),
            fixed("DELETE /api/plans/{id}", UsageAction.PLAN_DELETED),
            fixed("POST /api/salaries", UsageAction.SALARY_ADDED),
            fixed("PUT /api/salaries/{id}", UsageAction.SALARY_EDITED),
            fixed("DELETE /api/salaries/{id}", UsageAction.SALARY_DELETED),
            fixed("POST /api/subscriptions", UsageAction.RECURRING_PAYMENT_ADDED),
            fixed("PUT /api/subscriptions/{id}", UsageAction.RECURRING_PAYMENT_EDITED),
            fixed("DELETE /api/subscriptions/{id}", UsageAction.RECURRING_PAYMENT_DELETED),
            fixed("POST /api/savings/accounts", UsageAction.SAVINGS_ACCOUNT_ADDED),
            entry("PUT /api/savings/accounts/{id}", BY_SERVICE),
            fixed("DELETE /api/savings/accounts/{id}", UsageAction.SAVINGS_ACCOUNT_DELETED),
            fixed("POST /api/savings/accounts/{id}/deposit", UsageAction.ACCOUNT_DEPOSIT_LOGGED),
            fixed("POST /api/savings/accounts/{id}/withdrawal", UsageAction.ACCOUNT_WITHDRAWAL_LOGGED),
            fixed("POST /api/savings/accounts/{id}/link-transaction", UsageAction.ACCOUNT_LINKED),
            fixed("POST /api/savings/accounts/{id}/bulk-link-budget-item", UsageAction.ACCOUNT_ITEM_BULK_LINKED),
            fixed("POST /api/savings/accounts/{id}/bulk-link-transactions",
                    UsageAction.ACCOUNT_SELECTION_BULK_LINKED),
            fixed("PUT /api/savings/accounts/events/{eventId}", UsageAction.ACCOUNT_ENTRY_EDITED),
            entry("DELETE /api/savings/accounts/events/{eventId}", BY_SERVICE),
            fixed("POST /api/savings/funds", UsageAction.FUND_ADDED),
            fixed("PUT /api/savings/funds/{id}", UsageAction.FUND_EDITED),
            fixed("POST /api/savings/funds/{id}/close", UsageAction.FUND_CLOSED),
            fixed("DELETE /api/savings/funds/{id}", UsageAction.FUND_DELETED),
            fixed("POST /api/savings/events/deposit", UsageAction.FUND_DEPOSIT_LOGGED),
            fixed("POST /api/savings/events/withdrawal", UsageAction.FUND_WITHDRAWAL_LOGGED),
            fixed("POST /api/savings/events/reallocate", UsageAction.FUND_MONEY_MOVED),
            fixed("POST /api/savings/events/payout/{fundId}", UsageAction.FUND_PAID_OUT),
            fixed("PUT /api/savings/events/{id}", UsageAction.FUND_ENTRY_EDITED),
            fixed("POST /api/savings/events/link-transaction", UsageAction.FUND_LINKED),
            fixed("POST /api/savings/events/bulk-link-budget-item", UsageAction.FUND_ITEM_BULK_LINKED),
            fixed("POST /api/savings/events/bulk-link-transactions", UsageAction.FUND_SELECTION_BULK_LINKED),
            entry("DELETE /api/savings/events/{id}", BY_SERVICE),
            fixed("POST /api/net-worth/items", UsageAction.NET_WORTH_ITEM_ADDED),
            fixed("PUT /api/net-worth/items/{id}", UsageAction.NET_WORTH_ITEM_EDITED),
            fixed("DELETE /api/net-worth/items/{id}", UsageAction.NET_WORTH_ITEM_DELETED),
            fixed("PUT /api/net-worth/values", UsageAction.NET_WORTH_VALUES_SAVED));

    private final UsageRecorder recorder;

    private static Map.Entry<String, Optional<UsageAction>> fixed(String request, UsageAction action) {
        return entry(request, Optional.of(action));
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler,
                                Exception ex) {
        try {
            // Both checks: after an unhandled exception the status can still read 200 here
            if (ex != null || response.getStatus() < 200 || response.getStatus() >= 300) {
                return;
            }
            Optional<UsageAction> action = ACTIONS.get(request.getMethod() + " "
                    + request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE));
            if (action == null) {
                return;
            }
            recorder.record(action
                    .map(fixedAction -> List.of(new UsageNotes.Note(fixedAction, null)))
                    .orElseGet(() -> UsageNotes.of(request)));
        } catch (RuntimeException e) {
            log.warn("Usage not recorded: {}", e.getClass().getName());
        }
    }
}
