package com.budget.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/** Per-month rollup of a savings account's events, used by the grouped history dialog. */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AccountEventMonthSummaryDTO {
    /** Month key, formatted yyyy-MM. */
    private String month;
    private int count;
    private BigDecimal totalDeposits;
    private BigDecimal totalWithdrawals;
    /** Account balance after the last event of the month. */
    private BigDecimal endBalance;
}
