package com.budget.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@Data
public class SaveNetWorthValuesRequest {
    private List<Value> values;

    @Data
    public static class Value {
        private Long itemId;
        private LocalDate date;
        private BigDecimal amount; // null deletes the value on the date
    }
}
