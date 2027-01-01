package com.budget.dto;

import com.budget.model.TransactionType;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@Data
@NoArgsConstructor
public class YearReportDTO {
    private Integer year;
    private Boolean hasBudgets;
    private BigDecimal earnedIncome;
    private BigDecimal livingCosts;
    private BigDecimal leftOver;
    private BigDecimal movedIn;
    private BigDecimal takenOut;
    private BigDecimal totalSaved;
    private BigDecimal savingsRate; // null when income is zero or less
    private NetWorthReportDTO netWorth; // null for a future year, and for a past year with nothing up to its end
    private EmergencyFundDTO emergencyFund;
    private SavingsGoalsDTO savingsGoals; // null for a future year and without goals
    private TransactionGroupDTO needsLink;
    private TransactionGroupDTO possibleTransfers;
    private TransactionGroupDTO purchasesAsDeposits;
    private List<ReportSectionDTO> incomeSections;
    private List<ReportSectionDTO> livingSections;
    private List<PlanMissDTO> plansTooLow;
    private List<PlanMissDTO> plansTooHigh;
    private MissingDTO missing;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class NetWorthReportDTO {
        private LocalDate startDate;
        private LocalDate endDate;
        private NetWorthSavingsDTO savings; // null without counted accounts
        private List<NetWorthRowDTO> items;
        private BigDecimal start; // null when unknown
        private BigDecimal end;
        private BigDecimal change;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class NetWorthSavingsDTO {
        private BigDecimal start;
        private BigDecimal end;
        private BigDecimal change;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class NetWorthRowDTO {
        private Long id;
        private String name;
        private Boolean owed;
        private BigDecimal start; // positive, also when owed
        private LocalDate startValueDate;
        private BigDecimal end;
        private LocalDate endValueDate;
        private BigDecimal change; // the effect on net worth
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class EmergencyFundDTO {
        private List<String> names;
        private BigDecimal balance;
        private BigDecimal target;
        private BigDecimal progress;
        private Integer monthsAveraged;
        private BigDecimal averageMonthlyLivingCosts;
        private BigDecimal monthsCovered;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SavingsGoalsDTO {
        private List<GoalDTO> goals;
        private NotInFundDTO notInFund; // null without counted accounts or net worth
    }

    /** Over the report year: start + setAside - used - released = left. */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class GoalDTO {
        private Long fundId;
        private String name;
        private Boolean closed; // on or before the end date
        private Boolean deleted;
        private BigDecimal start;
        private BigDecimal deposits;
        private BigDecimal movedIn;
        private BigDecimal movedOut;
        private BigDecimal setAside; // deposits + movedIn - movedOut
        private BigDecimal used;
        private BigDecimal released;
        private BigDecimal left;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class NotInFundDTO {
        private BigDecimal start;
        private BigDecimal end;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class TransactionGroupDTO {
        private BigDecimal amount;
        private List<ReportTransactionDTO> transactions;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ReportTransactionDTO {
        private Long id;
        private LocalDate date;
        private String merchant;
        private TransactionType type;
        private BigDecimal amount;
        private String sectionName;
        private String itemName;
        // NO_ITEM, WRONG_MONTH, FUND_ONLY, NO_LINK, POSSIBLE_TRANSFER, LINKED_AS_DEPOSIT or PURCHASE_AS_DEPOSIT
        private String reason;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ReportSectionDTO {
        private String name;
        private BigDecimal amount;
        private BigDecimal share;
        private List<ReportItemDTO> items;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ReportItemDTO {
        private String name;
        private BigDecimal amount;
        private BigDecimal share;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PlanMissDTO {
        private String sectionName;
        private String itemName;
        private String kind; // LIVING, INCOME or SAVINGS
        private Integer monthsMissed;
        private Integer monthsCompared;
        private BigDecimal missedAmount;
        private BigDecimal averagePlanned;
        private BigDecimal averageActual;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class MissingDTO {
        private Integer count;
        private BigDecimal moneyOut;
        private BigDecimal moneyIn;
        private Integer noCategoryCount;
        private List<ReportTransactionDTO> transactions;
    }
}
