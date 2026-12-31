package com.budget.service;

import com.budget.dto.BudgetDTO;
import com.budget.dto.BudgetItemDTO;
import com.budget.dto.SectionDTO;
import com.budget.dto.YearReportDTO;
import com.budget.model.BudgetItem;
import com.budget.model.SavingsAccount;
import com.budget.model.SavingsAccountEvent;
import com.budget.model.SavingsAccountEventType;
import com.budget.model.SavingsEvent;
import com.budget.model.SavingsEventType;
import com.budget.model.SavingsFund;
import com.budget.model.Transaction;
import com.budget.model.TransactionType;
import com.budget.repository.SavingsAccountEventRepository;
import com.budget.repository.SavingsAccountRepository;
import com.budget.repository.SavingsEventRepository;
import com.budget.repository.SavingsFundRepository;
import com.budget.repository.TransactionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.regex.Pattern;

/** The read-only year report: annual summary, savings, spending, plan misses and missing transactions. */
@Service
@RequiredArgsConstructor
public class YearReportService {

    private static final BigDecimal MIN_MISS = new BigDecimal("20.00");
    private static final int MIN_MISSED_MONTHS = 3;
    private static final String OPENING_NOTE = "Initial balance";
    /** An item name such as "From Emergency Savings" or "From Buying Car Fund". */
    private static final Pattern TRANSFER_NAME =
            Pattern.compile("^from\\b.*\\b(savings?|funds?)\\b", Pattern.CASE_INSENSITIVE);

    private final BudgetService budgetService;
    private final TransactionRepository transactionRepository;
    private final SavingsAccountRepository savingsAccountRepository;
    private final SavingsAccountEventRepository savingsAccountEventRepository;
    private final SavingsFundRepository savingsFundRepository;
    private final SavingsEventRepository savingsEventRepository;

    /** One month of an item. Same-named items within the month are summed. */
    private static class MonthAmounts {
        BigDecimal planned = BigDecimal.ZERO;
        BigDecimal actual = BigDecimal.ZERO;
        BigDecimal movedIn = BigDecimal.ZERO;
        BigDecimal takenOut = BigDecimal.ZERO;
        BigDecimal needsLink = BigDecimal.ZERO;

        /** What an expense item really cost. */
        BigDecimal living() {
            return actual.subtract(movedIn).add(takenOut).subtract(needsLink);
        }

        /** What an income item really earned. */
        BigDecimal earned() {
            return actual.add(movedIn).subtract(takenOut).add(needsLink);
        }
    }

    /** An item across the year, matched by section name, income flag and item name. */
    private static class ItemYear {
        String sectionName;
        String itemName;
        boolean income;
        boolean savingsSection;
        int latestMonth;
        final Map<Integer, MonthAmounts> months = new TreeMap<>();

        BigDecimal sum(Function<MonthAmounts, BigDecimal> amount) {
            return months.values().stream().map(amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        }

        /** Living cost of an expense item, earned amount of an income item. */
        BigDecimal ranked() {
            return sum(income ? MonthAmounts::earned : MonthAmounts::living);
        }
    }

    private record ItemMonth(ItemYear item, int month) {}

    private record FundLink(SavingsEventType type, Long fundId, String fundName) {}

    @Transactional(readOnly = true)
    public YearReportDTO getYearReport(Integer year) {
        BudgetService.validateYearMonth(year, 1);
        LocalDate today = LocalDate.now();
        LocalDate startDate = LocalDate.of(year, 1, 1);
        LocalDate endDate = LocalDate.of(year, 12, 31);

        List<BudgetDTO> budgets = budgetService.loadYearBudgetsWithActuals(year);

        Map<String, ItemYear> items = new LinkedHashMap<>();
        Map<Long, ItemMonth> itemsById = new HashMap<>();
        Set<Long> excludedIds = new HashSet<>();
        BigDecimal totalIncome = BigDecimal.ZERO;
        BigDecimal totalExpenses = BigDecimal.ZERO;

        for (BudgetDTO budget : budgets) {
            totalIncome = totalIncome.add(budget.getTotalIncome());
            totalExpenses = totalExpenses.add(budget.getTotalExpenses());
            for (SectionDTO section : budget.getSections()) {
                boolean income = Boolean.TRUE.equals(section.getIsIncome());
                for (BudgetItemDTO item : section.getItems()) {
                    if (Boolean.TRUE.equals(item.getIsExcludedFromBudget())) {
                        excludedIds.add(item.getId());
                        continue;
                    }
                    String key = income + "\n" + section.getName().toLowerCase() + "\n" + item.getName().toLowerCase();
                    ItemYear itemYear = items.computeIfAbsent(key, k -> new ItemYear());
                    // Months arrive in ascending order, so the latest month's names win
                    itemYear.sectionName = section.getName();
                    itemYear.itemName = item.getName();
                    itemYear.income = income;
                    itemYear.savingsSection = !income && section.getName().trim().equalsIgnoreCase("Savings");
                    itemYear.latestMonth = budget.getMonth();

                    MonthAmounts month = itemYear.months.computeIfAbsent(budget.getMonth(), m -> new MonthAmounts());
                    month.planned = month.planned.add(item.getPlannedAmount());
                    month.actual = month.actual.add(item.getActualAmount());
                    itemsById.put(item.getId(), new ItemMonth(itemYear, budget.getMonth()));
                }
            }
        }

        Map<Long, SavingsAccountEventType> accountLinks = new HashMap<>();
        for (Object[] row : savingsAccountEventRepository.findLinksByTransactionDateBetween(startDate, endDate)) {
            accountLinks.put((Long) row[0], (SavingsAccountEventType) row[1]);
        }
        Map<Long, FundLink> fundLinks = new HashMap<>();
        for (Object[] row : savingsEventRepository.findLinksByTransactionDateBetween(startDate, endDate)) {
            fundLinks.put((Long) row[0], new FundLink((SavingsEventType) row[1], (Long) row[2], (String) row[3]));
        }

        Set<Integer> countedMonths = new HashSet<>();
        BigDecimal paidAmount = BigDecimal.ZERO;
        Map<Long, YearReportDTO.FundAmountDTO> paidByFund = new HashMap<>(); // null key: unknown fund
        List<YearReportDTO.ReportTransactionDTO> needsLink = new ArrayList<>();
        List<YearReportDTO.ReportTransactionDTO> possibleTransfers = new ArrayList<>();
        List<YearReportDTO.ReportTransactionDTO> missingRows = new ArrayList<>();
        int missingCount = 0;
        int noCategoryCount = 0;
        BigDecimal missingOut = BigDecimal.ZERO;
        BigDecimal missingIn = BigDecimal.ZERO;

        // Newest first, so the transaction lists need no further sorting
        for (Transaction transaction : transactionRepository.findForYearReport(startDate, endDate)) {
            BudgetItem budgetItem = transaction.getBudgetItem();
            BigDecimal amount = transaction.getAmount();
            boolean expense = transaction.getType() == TransactionType.EXPENSE;
            ItemMonth counted = budgetItem == null ? null : itemsById.get(budgetItem.getId());

            if (counted == null || counted.month() != transaction.getTransactionDate().getMonthValue()) {
                boolean excluded = budgetItem != null && (excludedIds.contains(budgetItem.getId())
                        || Boolean.TRUE.equals(budgetItem.getIsExcludedFromBudget()));
                if (excluded) {
                    continue;
                }
                missingCount++;
                if (expense) {
                    missingOut = missingOut.add(amount);
                } else {
                    missingIn = missingIn.add(amount);
                }
                if (budgetItem != null) {
                    missingRows.add(row(transaction, budgetItem.getSection().getName(), budgetItem.getName(),
                            "WRONG_MONTH"));
                } else if (transaction.getSection() == null) {
                    noCategoryCount++;
                } else {
                    missingRows.add(row(transaction, transaction.getSection().getName(), null, "NO_ITEM"));
                }
                continue;
            }

            ItemYear item = counted.item();
            MonthAmounts month = item.months.get(counted.month());
            countedMonths.add(counted.month());

            SavingsAccountEventType accountLink = accountLinks.get(transaction.getId());
            FundLink fundLink = fundLinks.get(transaction.getId());
            boolean fundWithdrawal = fundLink != null && fundLink.type() == SavingsEventType.WITHDRAWAL;

            // The order of these branches is the spec's treatment table
            if (expense) {
                if (accountLink == SavingsAccountEventType.DEPOSIT) {
                    month.movedIn = month.movedIn.add(amount);
                } else if (accountLink == SavingsAccountEventType.WITHDRAWAL || fundWithdrawal) {
                    paidAmount = paidAmount.add(amount);
                    Long fundId = fundWithdrawal ? fundLink.fundId() : null;
                    YearReportDTO.FundAmountDTO fund = paidByFund.computeIfAbsent(fundId,
                            id -> new YearReportDTO.FundAmountDTO(
                                    id == null ? null : fundLink.fundName(), BigDecimal.ZERO));
                    fund.setAmount(fund.getAmount().add(amount));
                } else if (fundLink != null && fundLink.type() == SavingsEventType.DEPOSIT_ALLOCATED
                        || item.savingsSection) {
                    month.needsLink = month.needsLink.add(amount);
                    needsLink.add(row(transaction, item.sectionName, item.itemName,
                            fundLink != null ? "FUND_ONLY" : "NO_LINK"));
                }
            } else if (accountLink == SavingsAccountEventType.WITHDRAWAL
                    || accountLink == null && item.savingsSection) {
                month.takenOut = month.takenOut.add(amount);
            } else if (item.income) {
                // Only a warning: nothing here changes a total
                String reason = possibleTransferReason(item.itemName, accountLink, fundLink);
                if (reason != null) {
                    possibleTransfers.add(row(transaction, item.sectionName, item.itemName, reason));
                }
            }
        }

        BigDecimal earnedIncome = BigDecimal.ZERO;
        BigDecimal livingCosts = BigDecimal.ZERO;
        BigDecimal movedIn = BigDecimal.ZERO;
        BigDecimal takenOut = BigDecimal.ZERO;
        for (ItemYear item : items.values()) {
            if (item.income) {
                earnedIncome = earnedIncome.add(item.ranked());
            } else {
                livingCosts = livingCosts.add(item.ranked());
            }
            movedIn = movedIn.add(item.sum(m -> m.movedIn));
            takenOut = takenOut.add(item.sum(m -> m.takenOut));
        }
        BigDecimal leftOver = totalIncome.subtract(totalExpenses);
        BigDecimal totalSaved = leftOver.add(movedIn).subtract(takenOut);

        YearReportDTO report = new YearReportDTO();
        report.setYear(year);
        report.setHasBudgets(!budgets.isEmpty());
        report.setEarnedIncome(earnedIncome);
        report.setLivingCosts(livingCosts);
        report.setLeftOver(leftOver);
        report.setMovedIn(movedIn);
        report.setTakenOut(takenOut);
        report.setTotalSaved(totalSaved);
        report.setSavingsRate(earnedIncome.signum() > 0
                ? totalSaved.divide(earnedIncome, 4, RoundingMode.HALF_UP)
                : null);
        report.setMovedInItems(movedItems(items, m -> m.movedIn));
        report.setTakenOutItems(movedItems(items, m -> m.takenOut));

        List<YearReportDTO.FundAmountDTO> funds = paidByFund.values().stream()
                .filter(f -> f.getAmount().signum() != 0)
                .sorted(Comparator.comparing((YearReportDTO.FundAmountDTO f) -> f.getName() == null)
                        .thenComparing(YearReportDTO.FundAmountDTO::getAmount, Comparator.reverseOrder()))
                .toList();
        report.setPaidFromSavings(new YearReportDTO.PaidFromSavingsDTO(paidAmount, funds));
        report.setNeedsLink(group(needsLink));
        report.setPossibleTransfers(group(possibleTransfers));
        report.setIncomeSections(sections(items, true, null));
        report.setLivingSections(sections(items, false, livingCosts));
        setPlanMisses(report, items, year, today);
        report.setMissing(new YearReportDTO.MissingDTO(
                missingCount, missingOut, missingIn, noCategoryCount, missingRows));

        if (year <= today.getYear()) {
            LocalDate balanceDate = year == today.getYear() ? today : endDate;
            report.setSavingsBalance(savingsBalance(startDate, balanceDate, year < today.getYear()));
            report.setEmergencyFund(emergencyFund(year, balanceDate, today, items, countedMonths));
        }
        return report;
    }

    /**
     * Why income without an account withdrawal link may be money taken from savings, or null if it does not look
     * like it.
     */
    private static String possibleTransferReason(String itemName, SavingsAccountEventType accountLink,
                                                 FundLink fundLink) {
        boolean transferName = TRANSFER_NAME.matcher(itemName.trim()).find();
        if (accountLink == SavingsAccountEventType.DEPOSIT) {
            return transferName ? "LINKED_AS_DEPOSIT" : null;
        }
        if (fundLink != null && fundLink.type() == SavingsEventType.WITHDRAWAL) {
            return "FUND_ONLY";
        }
        if (!transferName) {
            return null;
        }
        return fundLink != null ? "FUND_ONLY" : "POSSIBLE_TRANSFER";
    }

    private static YearReportDTO.ReportTransactionDTO row(Transaction transaction, String sectionName,
                                                          String itemName, String reason) {
        return new YearReportDTO.ReportTransactionDTO(
                transaction.getId(), transaction.getTransactionDate(), transaction.getMerchant(),
                transaction.getType(), transaction.getAmount(), sectionName, itemName, reason);
    }

    private static YearReportDTO.TransactionGroupDTO group(List<YearReportDTO.ReportTransactionDTO> rows) {
        BigDecimal amount = rows.stream()
                .map(YearReportDTO.ReportTransactionDTO::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return new YearReportDTO.TransactionGroupDTO(amount, rows);
    }

    private static List<YearReportDTO.MovedItemDTO> movedItems(Map<String, ItemYear> items,
                                                               Function<MonthAmounts, BigDecimal> amount) {
        return items.values().stream()
                .map(i -> new YearReportDTO.MovedItemDTO(i.sectionName, i.itemName, i.sum(amount), i.savingsSection))
                .filter(i -> i.getAmount().signum() != 0)
                .sorted(Comparator.comparing(YearReportDTO.MovedItemDTO::getAmount, Comparator.reverseOrder())
                        .thenComparing(YearReportDTO.MovedItemDTO::getItemName, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    /** Ranked sections with their items. Shares are of living costs, and null for income. */
    private static List<YearReportDTO.ReportSectionDTO> sections(Map<String, ItemYear> items, boolean income,
                                                                 BigDecimal livingCosts) {
        Map<String, List<ItemYear>> bySection = new LinkedHashMap<>();
        for (ItemYear item : items.values()) {
            if (item.income == income && item.ranked().signum() != 0) {
                bySection.computeIfAbsent(item.sectionName.toLowerCase(), k -> new ArrayList<>()).add(item);
            }
        }

        List<YearReportDTO.ReportSectionDTO> sections = new ArrayList<>();
        for (List<ItemYear> sectionItems : bySection.values()) {
            String name = sectionItems.stream()
                    .max(Comparator.comparingInt((ItemYear i) -> i.latestMonth))
                    .orElseThrow()
                    .sectionName;
            List<YearReportDTO.ReportItemDTO> rows = sectionItems.stream()
                    .map(i -> new YearReportDTO.ReportItemDTO(i.itemName, i.ranked(), share(i.ranked(), livingCosts)))
                    .sorted(Comparator.comparing(YearReportDTO.ReportItemDTO::getAmount, Comparator.reverseOrder())
                            .thenComparing(YearReportDTO.ReportItemDTO::getName, String.CASE_INSENSITIVE_ORDER))
                    .toList();
            BigDecimal amount = rows.stream()
                    .map(YearReportDTO.ReportItemDTO::getAmount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            sections.add(new YearReportDTO.ReportSectionDTO(name, amount, share(amount, livingCosts), rows));
        }
        sections.sort(Comparator.comparing(YearReportDTO.ReportSectionDTO::getAmount, Comparator.reverseOrder())
                .thenComparing(YearReportDTO.ReportSectionDTO::getName, String.CASE_INSENSITIVE_ORDER));
        return sections;
    }

    private static BigDecimal share(BigDecimal amount, BigDecimal livingCosts) {
        return livingCosts != null && livingCosts.signum() > 0
                ? amount.divide(livingCosts, 4, RoundingMode.HALF_UP)
                : null;
    }

    private static void setPlanMisses(YearReportDTO report, Map<String, ItemYear> items, int year, LocalDate today) {
        List<YearReportDTO.PlanMissDTO> tooLow = new ArrayList<>();
        List<YearReportDTO.PlanMissDTO> tooHigh = new ArrayList<>();
        int startedMonths = year < today.getYear() ? 12 : year == today.getYear() ? today.getMonthValue() : 0;

        for (ItemYear item : items.values()) {
            // An income item that only ever holds money taken out of savings has no plan to miss
            if (item.income && item.ranked().signum() == 0 && item.sum(m -> m.takenOut).signum() > 0) {
                continue;
            }
            String kind = kind(item);
            int compared = 0;
            int lowMonths = 0;
            int highMonths = 0;
            BigDecimal planned = BigDecimal.ZERO;
            BigDecimal actual = BigDecimal.ZERO;
            BigDecimal over = BigDecimal.ZERO;
            BigDecimal under = BigDecimal.ZERO;

            for (Map.Entry<Integer, MonthAmounts> entry : item.months.entrySet()) {
                if (entry.getKey() > startedMonths) {
                    continue;
                }
                MonthAmounts month = entry.getValue();
                BigDecimal monthActual = item.income ? month.earned() : month.actual;
                compared++;
                planned = planned.add(month.planned);
                actual = actual.add(monthActual);

                BigDecimal difference = monthActual.subtract(month.planned);
                boolean miss = difference.abs().compareTo(MIN_MISS) >= 0
                        && difference.abs().multiply(BigDecimal.TEN).compareTo(month.planned.abs()) > 0;
                if (!miss) {
                    continue;
                }
                if (difference.signum() > 0) {
                    lowMonths++;
                    over = over.add(difference);
                } else {
                    highMonths++;
                    under = under.add(difference.abs());
                }
            }

            if (compared == 0) {
                continue;
            }
            BigDecimal count = BigDecimal.valueOf(compared);
            BigDecimal averagePlanned = planned.divide(count, 2, RoundingMode.HALF_UP);
            BigDecimal averageActual = actual.divide(count, 2, RoundingMode.HALF_UP);
            if ("LIVING".equals(kind) && lowMonths >= MIN_MISSED_MONTHS) {
                tooLow.add(new YearReportDTO.PlanMissDTO(item.sectionName, item.itemName, kind,
                        lowMonths, compared, over, averagePlanned, averageActual));
            }
            if (highMonths >= MIN_MISSED_MONTHS) {
                tooHigh.add(new YearReportDTO.PlanMissDTO(item.sectionName, item.itemName, kind,
                        highMonths, compared, under, averagePlanned, averageActual));
            }
        }

        Comparator<YearReportDTO.PlanMissDTO> order = Comparator
                .comparing(YearReportDTO.PlanMissDTO::getMissedAmount, Comparator.reverseOrder())
                .thenComparing(YearReportDTO.PlanMissDTO::getItemName, String.CASE_INSENSITIVE_ORDER);
        tooLow.sort(order);
        tooHigh.sort(order);
        report.setPlansTooLow(tooLow);
        report.setPlansTooHigh(tooHigh);
    }

    private static String kind(ItemYear item) {
        if (item.income) {
            return "INCOME";
        }
        boolean onlySaving = item.sum(m -> m.movedIn.add(m.needsLink)).signum() > 0 && item.ranked().signum() == 0;
        return item.savingsSection || onlySaving ? "SAVINGS" : "LIVING";
    }

    /**
     * Balances of the active accounts on Jan 1 and the end date, worked back from the current balances.
     * An opening balance is never taken off, so it counts as if it had always been there.
     */
    private YearReportDTO.SavingsBalanceDTO savingsBalance(LocalDate startDate, LocalDate endDate, boolean pastYear) {
        List<SavingsAccount> accounts = savingsAccountRepository.findAllByIsActiveTrueOrderByNameAsc();
        if (accounts.isEmpty()) {
            return null;
        }
        List<SavingsAccountEvent> events = savingsAccountEventRepository.findAllOfActiveAccounts();
        if (pastYear && events.stream().noneMatch(e -> !e.getEventDate().isAfter(endDate))) {
            return null;
        }

        BigDecimal end = accounts.stream()
                .map(SavingsAccount::getBalance)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal linkedChange = BigDecimal.ZERO;
        BigDecimal otherChange = BigDecimal.ZERO;
        List<YearReportDTO.AssumedOpeningDTO> openings = new ArrayList<>();
        Set<Long> seenAccounts = new HashSet<>();

        // Events arrive by id, so the first one seen for an account is its first event
        for (SavingsAccountEvent event : events) {
            boolean first = seenAccounts.add(event.getAccount().getId());
            boolean deposit = event.getEventType() == SavingsAccountEventType.DEPOSIT;
            if (first && deposit && event.getTransaction() == null && OPENING_NOTE.equals(event.getNote())) {
                if (!event.getEventDate().isBefore(startDate)) {
                    openings.add(new YearReportDTO.AssumedOpeningDTO(
                            event.getAccount().getName(), event.getEventDate(), event.getAmount()));
                }
                continue;
            }
            BigDecimal signed = deposit ? event.getAmount() : event.getAmount().negate();
            if (event.getEventDate().isAfter(endDate)) {
                end = end.subtract(signed);
            } else if (!event.getEventDate().isBefore(startDate)) {
                if (event.getTransaction() != null) {
                    linkedChange = linkedChange.add(signed);
                } else {
                    otherChange = otherChange.add(signed);
                }
            }
        }

        openings.sort(Comparator.comparing(YearReportDTO.AssumedOpeningDTO::getOpenedOn)
                .thenComparing(YearReportDTO.AssumedOpeningDTO::getAccountName, String.CASE_INSENSITIVE_ORDER));
        BigDecimal change = linkedChange.add(otherChange);
        boolean hasRemovedAccounts = savingsAccountRepository.findAll().stream()
                .anyMatch(a -> !Boolean.TRUE.equals(a.getIsActive()));

        return new YearReportDTO.SavingsBalanceDTO(endDate, end.subtract(change), end, change,
                linkedChange, otherChange, openings, hasRemovedAccounts);
    }

    private YearReportDTO.EmergencyFundDTO emergencyFund(int year, LocalDate endDate, LocalDate today,
                                                         Map<String, ItemYear> items, Set<Integer> countedMonths) {
        List<String> names = new ArrayList<>();
        BigDecimal balance = BigDecimal.ZERO;
        BigDecimal target = BigDecimal.ZERO;
        boolean allHaveTargets = true;

        for (SavingsFund fund : savingsFundRepository.findAllByIsActiveTrueOrderByNameAsc()) {
            if (Boolean.TRUE.equals(fund.getIsSystemFund())
                    || !fund.getName().toLowerCase().contains("emergency")
                    || fund.isClosed() && !fund.getClosedDate().isAfter(endDate)) {
                continue;
            }
            List<SavingsEvent> events = savingsEventRepository.findByFundIdOrderByDateDesc(fund.getId());
            if (fund.getCreatedAt().toLocalDate().isAfter(endDate)
                    && events.stream().allMatch(e -> e.getEventDate().isAfter(endDate))) {
                continue;
            }

            BigDecimal fundBalance = fund.getBalance();
            for (SavingsEvent event : events) {
                if (!event.getEventDate().isAfter(endDate)) {
                    continue;
                }
                boolean adds = event.getEventType() == SavingsEventType.DEPOSIT_ALLOCATED
                        || event.getEventType() == SavingsEventType.REALLOCATION_IN;
                fundBalance = adds ? fundBalance.subtract(event.getAmount()) : fundBalance.add(event.getAmount());
            }

            names.add(fund.getName());
            balance = balance.add(fundBalance);
            if (fund.getTargetAmount() != null && fund.getTargetAmount().signum() > 0) {
                target = target.add(fund.getTargetAmount());
            } else {
                allHaveTargets = false;
            }
        }

        if (names.isEmpty()) {
            return null;
        }

        // Only months that are over and have transactions count towards the average
        List<Integer> months = countedMonths.stream()
                .filter(m -> YearMonth.of(year, m).atEndOfMonth().isBefore(today))
                .toList();
        BigDecimal livingCosts = items.values().stream()
                .filter(i -> !i.income)
                .flatMap(i -> i.months.entrySet().stream())
                .filter(e -> months.contains(e.getKey()))
                .map(e -> e.getValue().living())
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal average = null;
        BigDecimal monthsCovered = null;
        if (!months.isEmpty() && livingCosts.signum() > 0) {
            BigDecimal count = BigDecimal.valueOf(months.size());
            average = livingCosts.divide(count, 2, RoundingMode.HALF_UP);
            monthsCovered = balance.multiply(count).divide(livingCosts, 1, RoundingMode.HALF_UP);
        }

        return new YearReportDTO.EmergencyFundDTO(names, balance,
                allHaveTargets ? target : null,
                allHaveTargets ? balance.divide(target, 4, RoundingMode.HALF_UP) : null,
                months.size(), average, monthsCovered);
    }
}
