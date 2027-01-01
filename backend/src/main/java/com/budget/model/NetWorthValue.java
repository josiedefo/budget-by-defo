package com.budget.model;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;

/** An item's value on a date. It counts until the next one. */
@Entity
@Table(name = "net_worth_value")
@Data
@NoArgsConstructor
@AllArgsConstructor
public class NetWorthValue {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "item_id", nullable = false)
    private Long itemId;

    @Column(name = "value_date", nullable = false)
    private LocalDate valueDate;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;
}
