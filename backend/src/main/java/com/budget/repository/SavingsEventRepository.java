package com.budget.repository;

import com.budget.model.SavingsEvent;
import com.budget.model.SavingsEventType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface SavingsEventRepository extends JpaRepository<SavingsEvent, Long> {

    @Query("SELECT e FROM SavingsEvent e JOIN FETCH e.fund WHERE e.fund.id = :fundId ORDER BY e.eventDate DESC, e.createdAt DESC")
    List<SavingsEvent> findByFundIdOrderByDateDesc(@Param("fundId") Long fundId);

    @Query("SELECT COALESCE(SUM(e.amount), 0) FROM SavingsEvent e " +
           "WHERE e.fund.id = :fundId AND e.eventType = 'WITHDRAWAL' " +
           "AND YEAR(e.eventDate) = :year")
    BigDecimal sumWithdrawalsForFundInYear(@Param("fundId") Long fundId, @Param("year") int year);

    @Query("SELECT COALESCE(SUM(e.amount), 0) FROM SavingsEvent e " +
           "WHERE e.fund.id = :fundId AND e.eventType IN :types")
    BigDecimal sumAmountForFundByTypes(@Param("fundId") Long fundId,
                                       @Param("types") List<SavingsEventType> types);

    @Query("SELECT e FROM SavingsEvent e JOIN FETCH e.fund WHERE e.transactionRef = :transactionRef")
    Optional<SavingsEvent> findByTransactionRef(@Param("transactionRef") Long transactionRef);

    @Query("SELECT e FROM SavingsEvent e JOIN FETCH e.fund WHERE e.transactionRef IN :transactionRefs")
    List<SavingsEvent> findByTransactionRefIn(@Param("transactionRefs") List<Long> transactionRefs);

    @Query("SELECT e FROM SavingsEvent e JOIN FETCH e.fund")
    List<SavingsEvent> findAllWithFund();

    /** Rows of [transaction id, event type] for linked transactions dated in the range. */
    @Query("SELECT t.id, e.eventType FROM SavingsEvent e " +
           "JOIN Transaction t ON t.id = e.transactionRef " +
           "WHERE t.transactionDate BETWEEN :startDate AND :endDate")
    List<Object[]> findLinksByTransactionDateBetween(@Param("startDate") LocalDate startDate,
                                                     @Param("endDate") LocalDate endDate);
}
