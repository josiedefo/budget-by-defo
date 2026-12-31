package com.budget.repository;

import com.budget.model.Transaction;
import com.budget.model.TransactionType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@Repository
public interface TransactionRepository extends JpaRepository<Transaction, Long> {

    List<Transaction> findByTransactionDateBetweenOrderByTransactionDateDesc(
        LocalDate startDate, LocalDate endDate);

    List<Transaction> findByTypeOrderByTransactionDateDesc(TransactionType type);

    @Query("SELECT t FROM Transaction t " +
           "LEFT JOIN FETCH t.section " +
           "LEFT JOIN FETCH t.budgetItem bi " +
           "LEFT JOIN FETCH bi.section s " +
           "LEFT JOIN FETCH s.budget " +
           "WHERE t.transactionDate BETWEEN :startDate AND :endDate " +
           "ORDER BY t.transactionDate DESC, t.id DESC")
    List<Transaction> findForYearReport(
        @Param("startDate") LocalDate startDate,
        @Param("endDate") LocalDate endDate);

    List<Transaction> findBySectionIdOrderByTransactionDateDesc(Long sectionId);

    List<Transaction> findByBudgetItemIdOrderByTransactionDateDesc(Long budgetItemId);

    List<Transaction> findByBudgetItemIdAndTransactionDateBetweenOrderByTransactionDateAsc(
        Long budgetItemId, LocalDate startDate, LocalDate endDate);

    @Query(value = "SELECT t.* FROM transaction t " +
           "LEFT JOIN section s ON s.id = t.section_id " +
           "LEFT JOIN budget_item bi ON bi.id = t.budget_item_id " +
           "WHERE (CAST(:transactionId AS BIGINT) IS NULL OR t.id = CAST(:transactionId AS BIGINT)) " +
           "AND (CAST(:startDate AS DATE) IS NULL OR t.transaction_date >= CAST(:startDate AS DATE)) " +
           "AND (CAST(:endDate AS DATE) IS NULL OR t.transaction_date <= CAST(:endDate AS DATE)) " +
           "AND (CAST(:type AS VARCHAR) IS NULL OR t.type = CAST(:type AS VARCHAR)) " +
           "AND (CAST(:sectionId AS BIGINT) IS NULL OR s.id = CAST(:sectionId AS BIGINT)) " +
           "AND (CAST(:budgetItemId AS BIGINT) IS NULL OR bi.id = CAST(:budgetItemId AS BIGINT)) " +
           "AND (CAST(:sectionName AS VARCHAR) IS NULL OR s.name = CAST(:sectionName AS VARCHAR)) " +
           "AND (CAST(:budgetItemName AS VARCHAR) IS NULL OR bi.name = CAST(:budgetItemName AS VARCHAR)) " +
           "AND (CAST(:merchant AS VARCHAR) IS NULL OR LOWER(t.merchant) LIKE CAST(:merchant AS VARCHAR)) " +
           "AND (CAST(:amount AS NUMERIC) IS NULL OR t.amount = CAST(:amount AS NUMERIC)) " +
           "AND (:uncategorized = false OR t.section_id IS NULL) " +
           "ORDER BY t.transaction_date DESC",
           countQuery = "SELECT COUNT(*) FROM transaction t " +
           "LEFT JOIN section s ON s.id = t.section_id " +
           "LEFT JOIN budget_item bi ON bi.id = t.budget_item_id " +
           "WHERE (CAST(:transactionId AS BIGINT) IS NULL OR t.id = CAST(:transactionId AS BIGINT)) " +
           "AND (CAST(:startDate AS DATE) IS NULL OR t.transaction_date >= CAST(:startDate AS DATE)) " +
           "AND (CAST(:endDate AS DATE) IS NULL OR t.transaction_date <= CAST(:endDate AS DATE)) " +
           "AND (CAST(:type AS VARCHAR) IS NULL OR t.type = CAST(:type AS VARCHAR)) " +
           "AND (CAST(:sectionId AS BIGINT) IS NULL OR s.id = CAST(:sectionId AS BIGINT)) " +
           "AND (CAST(:budgetItemId AS BIGINT) IS NULL OR bi.id = CAST(:budgetItemId AS BIGINT)) " +
           "AND (CAST(:sectionName AS VARCHAR) IS NULL OR s.name = CAST(:sectionName AS VARCHAR)) " +
           "AND (CAST(:budgetItemName AS VARCHAR) IS NULL OR bi.name = CAST(:budgetItemName AS VARCHAR)) " +
           "AND (CAST(:merchant AS VARCHAR) IS NULL OR LOWER(t.merchant) LIKE CAST(:merchant AS VARCHAR)) " +
           "AND (CAST(:amount AS NUMERIC) IS NULL OR t.amount = CAST(:amount AS NUMERIC)) " +
           "AND (:uncategorized = false OR t.section_id IS NULL)",
           nativeQuery = true)
    Page<Transaction> findWithFilters(
        @Param("transactionId") Long transactionId,
        @Param("startDate") LocalDate startDate,
        @Param("endDate") LocalDate endDate,
        @Param("type") String type,
        @Param("sectionId") Long sectionId,
        @Param("budgetItemId") Long budgetItemId,
        @Param("sectionName") String sectionName,
        @Param("budgetItemName") String budgetItemName,
        @Param("merchant") String merchant,
        @Param("amount") BigDecimal amount,
        @Param("uncategorized") boolean uncategorized,
        Pageable pageable);

    @Query(value = "SELECT t.id FROM transaction t " +
           "LEFT JOIN section s ON s.id = t.section_id " +
           "LEFT JOIN budget_item bi ON bi.id = t.budget_item_id " +
           "WHERE (CAST(:transactionId AS BIGINT) IS NULL OR t.id = CAST(:transactionId AS BIGINT)) " +
           "AND (CAST(:startDate AS DATE) IS NULL OR t.transaction_date >= CAST(:startDate AS DATE)) " +
           "AND (CAST(:endDate AS DATE) IS NULL OR t.transaction_date <= CAST(:endDate AS DATE)) " +
           "AND (CAST(:type AS VARCHAR) IS NULL OR t.type = CAST(:type AS VARCHAR)) " +
           "AND (CAST(:sectionId AS BIGINT) IS NULL OR s.id = CAST(:sectionId AS BIGINT)) " +
           "AND (CAST(:budgetItemId AS BIGINT) IS NULL OR bi.id = CAST(:budgetItemId AS BIGINT)) " +
           "AND (CAST(:sectionName AS VARCHAR) IS NULL OR s.name = CAST(:sectionName AS VARCHAR)) " +
           "AND (CAST(:budgetItemName AS VARCHAR) IS NULL OR bi.name = CAST(:budgetItemName AS VARCHAR)) " +
           "AND (CAST(:merchant AS VARCHAR) IS NULL OR LOWER(t.merchant) LIKE CAST(:merchant AS VARCHAR)) " +
           "AND (CAST(:amount AS NUMERIC) IS NULL OR t.amount = CAST(:amount AS NUMERIC)) " +
           "AND (:uncategorized = false OR t.section_id IS NULL) " +
           "ORDER BY t.transaction_date DESC",
           nativeQuery = true)
    List<Long> findMatchingIds(
        @Param("transactionId") Long transactionId,
        @Param("startDate") LocalDate startDate,
        @Param("endDate") LocalDate endDate,
        @Param("type") String type,
        @Param("sectionId") Long sectionId,
        @Param("budgetItemId") Long budgetItemId,
        @Param("sectionName") String sectionName,
        @Param("budgetItemName") String budgetItemName,
        @Param("merchant") String merchant,
        @Param("amount") BigDecimal amount,
        @Param("uncategorized") boolean uncategorized);

    @Query("SELECT SUM(t.amount) FROM Transaction t WHERE t.type = :type AND " +
           "t.transactionDate BETWEEN :startDate AND :endDate")
    BigDecimal sumAmountByTypeAndDateRange(
        @Param("type") TransactionType type,
        @Param("startDate") LocalDate startDate,
        @Param("endDate") LocalDate endDate);

    @Query("SELECT SUM(CASE WHEN t.type = com.budget.model.TransactionType.INCOME THEN t.amount ELSE -t.amount END) " +
           "FROM Transaction t " +
           "WHERE t.budgetItem.id = :budgetItemId " +
           "AND t.transactionDate BETWEEN :startDate AND :endDate")
    BigDecimal sumAmountByBudgetItemIdAndDateRange(
        @Param("budgetItemId") Long budgetItemId,
        @Param("startDate") LocalDate startDate,
        @Param("endDate") LocalDate endDate);

    @Query("SELECT t.budgetItem.id, " +
           "SUM(CASE WHEN t.type = com.budget.model.TransactionType.INCOME THEN t.amount ELSE -t.amount END) " +
           "FROM Transaction t " +
           "WHERE t.budgetItem IS NOT NULL " +
           "AND t.transactionDate >= :startDate " +
           "AND t.transactionDate <= :endDate " +
           "GROUP BY t.budgetItem.id")
    List<Object[]> sumAmountsByBudgetItemAndDateRange(
        @Param("startDate") LocalDate startDate,
        @Param("endDate") LocalDate endDate);
}
