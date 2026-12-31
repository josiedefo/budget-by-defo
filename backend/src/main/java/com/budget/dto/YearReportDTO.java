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
    private SavingsBalanceDTO savingsBalance;
    private EmergencyFundDTO emergencyFund;
    private List<MovedItemDTO> movedInItems;
    private List<MovedItemDTO> takenOutItems;
    private PaidFromSavingsDTO paidFromSavings;
    private TransactionGroupDTO needsLink;
    private TransactionGroupDTO possibleTransfers;
    private List<ReportSectionDTO> incomeSections;
    private List<ReportSectionDTO> livingSections;
    private List<PlanMissDTO> plansTooLow;
    private List<PlanMissDTO> plansTooHigh;
    private MissingDTO missing;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SavingsBalanceDTO {
        private LocalDate endDate;
        private BigDecimal start;
        private BigDecimal end;
        private BigDecimal change;
        private BigDecimal linkedChange;
        private BigDecimal otherChange;
        private List<AssumedOpeningDTO> assumedOpenings;
        private Boolean hasRemovedAccounts;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AssumedOpeningDTO {
        private String accountName;
        private LocalDate openedOn;
        private BigDecimal amount;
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
    public static class MovedItemDTO {
        private String sectionName;
        private String itemName;
        private BigDecimal amount;
        private Boolean inSavingsSection;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PaidFromSavingsDTO {
        private BigDecimal amount;
        private List<FundAmountDTO> funds;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class FundAmountDTO {
        private String name; // null when the fund is unknown
        private BigDecimal amount;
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
        private String reason; // NO_ITEM, WRONG_MONTH, FUND_ONLY, NO_LINK, POSSIBLE_TRANSFER or LINKED_AS_DEPOSIT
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
