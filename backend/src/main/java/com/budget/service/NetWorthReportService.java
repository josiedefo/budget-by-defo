package com.budget.service;

import com.budget.dto.YearReportDTO;
import com.budget.model.NetWorthItem;
import com.budget.model.NetWorthValue;
import com.budget.model.SavingsAccount;
import com.budget.model.SavingsAccountEvent;
import com.budget.model.SavingsAccountEventType;
import com.budget.model.SavingsEvent;
import com.budget.model.SavingsEventType;
import com.budget.model.SavingsFund;
import com.budget.repository.NetWorthItemRepository;
import com.budget.repository.NetWorthValueRepository;
import com.budget.repository.SavingsAccountEventRepository;
import com.budget.repository.SavingsAccountRepository;
import com.budget.repository.SavingsEventRepository;
import com.budget.repository.SavingsFundRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Net worth and the savings goals at the start and the end of a report year. Called within the year report's
 * transaction.
 */
@Service
@RequiredArgsConstructor
public class NetWorthReportService {

    private static final String OPENING_NOTE = "Initial balance";

    private final SavingsAccountRepository savingsAccountRepository;
    private final SavingsAccountEventRepository savingsAccountEventRepository;
    private final NetWorthItemRepository itemRepository;
    private final NetWorthValueRepository valueRepository;
    private final SavingsFundRepository savingsFundRepository;
    private final SavingsEventRepository savingsEventRepository;

    /**
     * Net worth on the start date and the end date, or null for a future year and for a past year with nothing
     * up to the end date.
     *
     * @param startDate December 31 of the year before
     * @param endDate   today for the current year, December 31 for a past year
     */
    public YearReportDTO.NetWorthReportDTO netWorth(int year, LocalDate startDate, LocalDate endDate,
                                                    LocalDate today) {
        if (year > today.getYear()) {
            return null;
        }
        boolean pastYear = year < today.getYear();

        // External accounts are not counted: their full value is entered in the list
        List<SavingsAccount> accounts = savingsAccountRepository.findAllByIsActiveTrueOrderByNameAsc().stream()
                .filter(a -> !Boolean.TRUE.equals(a.getIsExternal()))
                .toList();
        List<SavingsAccountEvent> events = savingsAccountEventRepository.findAllOfActiveAccounts().stream()
                .filter(e -> !Boolean.TRUE.equals(e.getAccount().getIsExternal()))
                .toList();
        List<NetWorthItem> items = itemRepository.findAllByOrderByOwedAscIdAsc();
        Map<Long, List<NetWorthValue>> values = valueRepository.findAllByOrderByValueDateAsc().stream()
                .collect(Collectors.groupingBy(NetWorthValue::getItemId));

        boolean hasValue = values.values().stream()
                .flatMap(List::stream)
                .anyMatch(v -> !v.getValueDate().isAfter(endDate));
        if (pastYear && !hasValue && events.stream().allMatch(e -> e.getEventDate().isAfter(endDate))) {
            return null;
        }

        YearReportDTO.NetWorthSavingsDTO savings = accounts.isEmpty()
                ? null
                : savings(accounts, events, startDate, endDate);

        List<YearReportDTO.NetWorthRowDTO> rows = new ArrayList<>();
        BigDecimal start = savings == null ? BigDecimal.ZERO : savings.getStart();
        BigDecimal end = savings == null ? BigDecimal.ZERO : savings.getEnd();
        boolean startKnown = true;

        for (NetWorthItem item : items) {
            List<NetWorthValue> history = values.getOrDefault(item.getId(), List.of());
            NetWorthValue atStart = valueOn(history, startDate);
            NetWorthValue atEnd = valueOn(history, endDate);

            if (atEnd == null) {
                // Only an item without any value is asked for, and only in the current year
                if (history.isEmpty() && !pastYear) {
                    rows.add(row(item, null, null));
                }
                continue;
            }
            // Zero at the end, and zero at the start or no earlier value at all: not part of this year.
            // With an earlier value in the year, the missing start stays unknown.
            if (atEnd.getAmount().signum() == 0
                    && (atStart == null ? history.get(0) == atEnd : atStart.getAmount().signum() == 0)) {
                continue;
            }
            rows.add(row(item, atStart, atEnd));

            boolean owed = Boolean.TRUE.equals(item.getOwed());
            end = owed ? end.subtract(atEnd.getAmount()) : end.add(atEnd.getAmount());
            if (atStart == null) {
                startKnown = false;
            } else {
                start = owed ? start.subtract(atStart.getAmount()) : start.add(atStart.getAmount());
            }
        }

        // There is no net worth until an item has a value
        BigDecimal netEnd = hasValue ? end : null;
        BigDecimal netStart = hasValue && startKnown ? start : null;
        return new YearReportDTO.NetWorthReportDTO(startDate, endDate, savings, rows, netStart, netEnd,
                netStart == null ? null : netEnd.subtract(netStart));
    }

    /**
     * What each goal set aside, used and had left between the two dates, or null without a goal to show.
     * A goal is any fund but Unassigned, also a deleted one.
     *
     * @param savings the savings figures of net worth, or null when there are none
     */
    public YearReportDTO.SavingsGoalsDTO savingsGoals(LocalDate startDate, LocalDate endDate,
                                                      YearReportDTO.NetWorthSavingsDTO savings) {
        Map<Long, List<SavingsEvent>> events = savingsEventRepository.findAllWithFund().stream()
                .collect(Collectors.groupingBy(e -> e.getFund().getId()));

        List<YearReportDTO.GoalDTO> goals = savingsFundRepository.findAll().stream()
                .filter(f -> !Boolean.TRUE.equals(f.getIsSystemFund()))
                .map(f -> goal(f, events.getOrDefault(f.getId(), List.of()), startDate, endDate))
                .filter(NetWorthReportService::hasFigures)
                .sorted(Comparator.comparing(YearReportDTO.GoalDTO::getClosed)
                        .thenComparing(YearReportDTO.GoalDTO::getLeft, Comparator.reverseOrder())
                        .thenComparing(YearReportDTO.GoalDTO::getName, String.CASE_INSENSITIVE_ORDER))
                .toList();
        if (goals.isEmpty()) {
            return null;
        }

        YearReportDTO.NotInFundDTO notInFund = savings == null
                ? null
                : new YearReportDTO.NotInFundDTO(
                        savings.getStart().subtract(total(goals, YearReportDTO.GoalDTO::getStart)),
                        savings.getEnd().subtract(total(goals, YearReportDTO.GoalDTO::getLeft)));
        return new YearReportDTO.SavingsGoalsDTO(goals, notInFund);
    }

    /** One fund's figures. Events count on their real date, and the balance is worked back from the current one. */
    private static YearReportDTO.GoalDTO goal(SavingsFund fund, List<SavingsEvent> events,
                                              LocalDate startDate, LocalDate endDate) {
        BigDecimal left = fund.getBalance();
        Map<SavingsEventType, BigDecimal> inYear = new EnumMap<>(SavingsEventType.class);
        for (SavingsEvent event : events) {
            if (event.getEventDate().isAfter(endDate)) {
                boolean adds = event.getEventType() == SavingsEventType.DEPOSIT_ALLOCATED
                        || event.getEventType() == SavingsEventType.REALLOCATION_IN;
                left = adds ? left.subtract(event.getAmount()) : left.add(event.getAmount());
            } else if (event.getEventDate().isAfter(startDate)) {
                inYear.merge(event.getEventType(), event.getAmount(), BigDecimal::add);
            }
        }

        BigDecimal deposits = inYear.getOrDefault(SavingsEventType.DEPOSIT_ALLOCATED, BigDecimal.ZERO);
        BigDecimal movedIn = inYear.getOrDefault(SavingsEventType.REALLOCATION_IN, BigDecimal.ZERO);
        BigDecimal movedOut = inYear.getOrDefault(SavingsEventType.REALLOCATION_OUT, BigDecimal.ZERO);
        BigDecimal setAside = deposits.add(movedIn).subtract(movedOut);
        BigDecimal used = inYear.getOrDefault(SavingsEventType.WITHDRAWAL, BigDecimal.ZERO)
                .add(inYear.getOrDefault(SavingsEventType.PAYOUT, BigDecimal.ZERO));
        BigDecimal released = inYear.getOrDefault(SavingsEventType.CLOSE_RELEASE, BigDecimal.ZERO);
        BigDecimal start = left.subtract(setAside).add(used).add(released);

        boolean closed = fund.isClosed() && !fund.getClosedDate().isAfter(endDate);
        return new YearReportDTO.GoalDTO(fund.getId(), fund.getName(), closed,
                !Boolean.TRUE.equals(fund.getIsActive()),
                start, deposits, movedIn, movedOut, setAside, used, released, left);
    }

    private static boolean hasFigures(YearReportDTO.GoalDTO goal) {
        return Stream.of(goal.getStart(), goal.getDeposits(), goal.getMovedIn(), goal.getMovedOut(),
                        goal.getSetAside(), goal.getUsed(), goal.getReleased(), goal.getLeft())
                .anyMatch(amount -> amount.signum() != 0);
    }

    private static BigDecimal total(List<YearReportDTO.GoalDTO> goals,
                                    Function<YearReportDTO.GoalDTO, BigDecimal> amount) {
        return goals.stream().map(amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** The latest value dated on or before the date, from a history that is oldest first. */
    private static NetWorthValue valueOn(List<NetWorthValue> history, LocalDate date) {
        NetWorthValue latest = null;
        for (NetWorthValue value : history) {
            if (!value.getValueDate().isAfter(date)) {
                latest = value;
            }
        }
        return latest;
    }

    private static YearReportDTO.NetWorthRowDTO row(NetWorthItem item, NetWorthValue start, NetWorthValue end) {
        BigDecimal change = null;
        if (start != null && end != null) {
            // The effect on net worth, so paying off a debt counts up
            change = Boolean.TRUE.equals(item.getOwed())
                    ? start.getAmount().subtract(end.getAmount())
                    : end.getAmount().subtract(start.getAmount());
        }
        return new YearReportDTO.NetWorthRowDTO(item.getId(), item.getName(), item.getOwed(),
                start == null ? null : start.getAmount(), start == null ? null : start.getValueDate(),
                end == null ? null : end.getAmount(), end == null ? null : end.getValueDate(),
                change);
    }

    /**
     * Balances of the counted accounts on the two dates, worked back from the current balances.
     * An opening balance is never taken off, so it counts as if it had always been there.
     */
    private static YearReportDTO.NetWorthSavingsDTO savings(List<SavingsAccount> accounts,
                                                            List<SavingsAccountEvent> events,
                                                            LocalDate startDate, LocalDate endDate) {
        BigDecimal end = accounts.stream()
                .map(SavingsAccount::getBalance)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal change = BigDecimal.ZERO;
        Set<Long> seenAccounts = new HashSet<>();

        // Events arrive by id, so the first one seen for an account is its first event
        for (SavingsAccountEvent event : events) {
            boolean first = seenAccounts.add(event.getAccount().getId());
            boolean deposit = event.getEventType() == SavingsAccountEventType.DEPOSIT;
            if (first && deposit && event.getTransaction() == null && OPENING_NOTE.equals(event.getNote())) {
                continue;
            }
            BigDecimal signed = deposit ? event.getAmount() : event.getAmount().negate();
            if (event.getEventDate().isAfter(endDate)) {
                end = end.subtract(signed);
            } else if (event.getEventDate().isAfter(startDate)) {
                change = change.add(signed);
            }
        }

        return new YearReportDTO.NetWorthSavingsDTO(end.subtract(change), end, change);
    }
}
