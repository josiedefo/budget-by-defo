package com.budget.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class AccountEventMonthsDTO {
    /** Years that have at least one event, newest first. */
    private List<Integer> years;
    /** Month summaries (optionally limited to one year), newest first. */
    private List<AccountEventMonthSummaryDTO> months;
}
