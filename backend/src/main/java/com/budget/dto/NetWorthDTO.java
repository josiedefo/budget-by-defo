package com.budget.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** The list of what the household owns and owes, with all its values. */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class NetWorthDTO {
    private LocalDate today;
    private List<ItemDTO> items;
    private List<String> suggestions; // External accounts that no item is named after

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ItemDTO {
        private Long id;
        private String name;
        private Boolean owed;
        private List<ValueDTO> values; // oldest first
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ValueDTO {
        private LocalDate date;
        private BigDecimal amount;
    }
}
