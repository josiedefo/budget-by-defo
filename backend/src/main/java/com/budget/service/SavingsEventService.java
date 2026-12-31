package com.budget.service;

import com.budget.dto.BulkLinkBudgetItemToFundRequest;
import com.budget.dto.BulkLinkResult;
import com.budget.dto.BulkLinkTransactionsToFundRequest;
import com.budget.dto.LinkTransactionToFundRequest;
import com.budget.dto.LogDepositRequest;
import com.budget.dto.LogWithdrawalRequest;
import com.budget.dto.ReallocateRequest;
import com.budget.dto.SavingsEventDTO;
import com.budget.dto.UpdateSavingsEventRequest;
import com.budget.model.FundGoalType;
import com.budget.model.SavingsAccountEvent;
import com.budget.model.SavingsAccountEventType;
import com.budget.model.SavingsEvent;
import com.budget.model.SavingsEventType;
import com.budget.model.SavingsFund;
import com.budget.model.Transaction;
import com.budget.repository.SavingsAccountEventRepository;
import com.budget.repository.SavingsAccountRepository;
import com.budget.repository.SavingsEventRepository;
import com.budget.repository.SavingsFundRepository;
import com.budget.repository.TransactionRepository;
import com.budget.usage.UsageAction;
import com.budget.usage.UsageNotes;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class SavingsEventService {

    private final SavingsFundRepository savingsFundRepository;
    private final SavingsAccountRepository savingsAccountRepository;
    private final SavingsEventRepository savingsEventRepository;
    private final SavingsFundService savingsFundService;
    private final TransactionRepository transactionRepository;
    private final SavingsAccountEventRepository savingsAccountEventRepository;

    public List<SavingsEventDTO> getEventsForFund(Long fundId) {
        return savingsEventRepository.findByFundIdOrderByDateDesc(fundId)
                .stream()
                .map(SavingsEventDTO::fromEntity)
                .collect(Collectors.toList());
    }

    @Transactional
    public SavingsEventDTO logDeposit(LogDepositRequest request) {
        // Determine target fund
        SavingsFund targetFund;
        if (request.getTargetFundId() != null) {
            targetFund = savingsFundRepository.findById(request.getTargetFundId())
                    .orElseThrow(() -> new EntityNotFoundException("Fund not found: " + request.getTargetFundId()));
            if (!targetFund.getIsActive()) {
                throw new IllegalStateException("Cannot deposit into an inactive fund");
            }
            requireNotClosed(targetFund);
        } else {
            targetFund = savingsFundService.getOrCreateUnassignedFund();
        }

        // Pool enforcement: sum of all active fund balances + new deposit <= total pool balance
        BigDecimal currentFundTotal = savingsFundRepository.sumAllActiveFundBalances();
        BigDecimal poolBalance = savingsAccountRepository.sumActiveBalances();
        if (currentFundTotal.add(request.getAmount()).compareTo(poolBalance) > 0) {
            throw new IllegalStateException(
                    "Deposit would exceed savings pool. Pool balance: " + poolBalance +
                    ", current fund total: " + currentFundTotal +
                    ", deposit amount: " + request.getAmount());
        }

        targetFund.setBalance(targetFund.getBalance().add(request.getAmount()));
        savingsFundRepository.save(targetFund);

        SavingsEvent event = buildEvent(targetFund, SavingsEventType.DEPOSIT_ALLOCATED,
                request.getAmount(), request.getEventDate(), request.getNote());
        event = savingsEventRepository.save(event);
        return SavingsEventDTO.fromEntity(event);
    }

    @Transactional
    public SavingsEventDTO logWithdrawal(LogWithdrawalRequest request) {
        SavingsFund fund = savingsFundRepository.findById(request.getFundId())
                .orElseThrow(() -> new EntityNotFoundException("Fund not found: " + request.getFundId()));
        requireNotClosed(fund);

        if (fund.getBalance().compareTo(request.getAmount()) < 0) {
            throw new IllegalStateException(
                    "Insufficient fund balance. Fund balance: " + fund.getBalance() +
                    ", withdrawal amount: " + request.getAmount());
        }

        fund.setBalance(fund.getBalance().subtract(request.getAmount()));
        savingsFundRepository.save(fund);

        SavingsEvent event = buildEvent(fund, SavingsEventType.WITHDRAWAL,
                request.getAmount(), request.getEventDate(), request.getNote());
        event = savingsEventRepository.save(event);
        return SavingsEventDTO.fromEntity(event);
    }

    @Transactional
    public List<SavingsEventDTO> reallocate(ReallocateRequest request) {
        if (request.getSourceFundId().equals(request.getDestinationFundId())) {
            throw new IllegalArgumentException("Source and destination funds must be different");
        }

        SavingsFund source = savingsFundRepository.findById(request.getSourceFundId())
                .orElseThrow(() -> new EntityNotFoundException("Source fund not found: " + request.getSourceFundId()));
        SavingsFund destination = savingsFundRepository.findById(request.getDestinationFundId())
                .orElseThrow(() -> new EntityNotFoundException("Destination fund not found: " + request.getDestinationFundId()));

        requireNotClosed(source);
        requireNotClosed(destination);

        if (source.getBalance().compareTo(request.getAmount()) < 0) {
            throw new IllegalStateException(
                    "Insufficient source fund balance. Balance: " + source.getBalance() +
                    ", reallocation amount: " + request.getAmount());
        }

        source.setBalance(source.getBalance().subtract(request.getAmount()));
        destination.setBalance(destination.getBalance().add(request.getAmount()));
        savingsFundRepository.save(source);
        savingsFundRepository.save(destination);

        LocalDate eventDate = LocalDate.now();
        SavingsEvent outEvent = buildEvent(source, SavingsEventType.REALLOCATION_OUT,
                request.getAmount(), eventDate, request.getNote());
        SavingsEvent inEvent = buildEvent(destination, SavingsEventType.REALLOCATION_IN,
                request.getAmount(), eventDate, request.getNote());

        outEvent = savingsEventRepository.save(outEvent);
        inEvent = savingsEventRepository.save(inEvent);

        // Cross-link the paired events so either can be found from the other
        outEvent.setPairedEventId(inEvent.getId());
        inEvent.setPairedEventId(outEvent.getId());
        outEvent = savingsEventRepository.save(outEvent);
        inEvent = savingsEventRepository.save(inEvent);

        return List.of(SavingsEventDTO.fromEntity(outEvent), SavingsEventDTO.fromEntity(inEvent));
    }

    @Transactional
    public SavingsEventDTO processPayout(Long fundId) {
        SavingsFund fund = savingsFundRepository.findById(fundId)
                .orElseThrow(() -> new EntityNotFoundException("Fund not found: " + fundId));

        requireNotClosed(fund);
        if (fund.getGoalType() != FundGoalType.SPEND_DOWN) {
            throw new IllegalStateException("Payout can only be processed for SPEND_DOWN funds");
        }
        if (fund.getPayoutDate() == null || fund.getPayoutDate().isAfter(LocalDate.now())) {
            throw new IllegalStateException("Payout date has not been reached yet");
        }
        if (fund.getBalance().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalStateException("Fund has no balance to pay out");
        }

        BigDecimal payoutAmount = fund.getPayoutAmount() != null
                ? fund.getPayoutAmount().min(fund.getBalance())
                : fund.getBalance();

        fund.setBalance(fund.getBalance().subtract(payoutAmount));
        savingsFundRepository.save(fund);

        SavingsEvent event = buildEvent(fund, SavingsEventType.PAYOUT,
                payoutAmount, LocalDate.now(), "System payout");
        event = savingsEventRepository.save(event);
        return SavingsEventDTO.fromEntity(event);
    }

    @Transactional
    public SavingsEventDTO updateEvent(Long id, UpdateSavingsEventRequest request) {
        SavingsEvent event = savingsEventRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Event not found: " + id));

        SavingsEventType type = event.getEventType();

        if (type == SavingsEventType.REALLOCATION_IN || type == SavingsEventType.REALLOCATION_OUT) {
            return updateReallocationEvent(event, request);
        }

        if (type != SavingsEventType.DEPOSIT_ALLOCATED && type != SavingsEventType.WITHDRAWAL) {
            throw new IllegalStateException("Cannot edit this event type");
        }

        SavingsFund fund = event.getFund();
        BigDecimal oldAmount = event.getAmount();
        BigDecimal newAmount = request.getAmount();

        if (type == SavingsEventType.DEPOSIT_ALLOCATED) {
            BigDecimal updatedBalance = fund.getBalance().subtract(oldAmount).add(newAmount);
            if (updatedBalance.compareTo(BigDecimal.ZERO) < 0) {
                throw new IllegalStateException(
                        "Updated amount would result in negative fund balance. Fund balance: " + fund.getBalance());
            }
            // Pool enforcement
            BigDecimal otherFundsTotal = savingsFundRepository.sumAllActiveFundBalances().subtract(fund.getBalance());
            BigDecimal poolBalance = savingsAccountRepository.sumActiveBalances();
            if (otherFundsTotal.add(updatedBalance).compareTo(poolBalance) > 0) {
                throw new IllegalStateException(
                        "Updated amount would exceed savings pool. Pool balance: " + poolBalance);
            }
            fund.setBalance(updatedBalance);
        } else {
            // WITHDRAWAL
            BigDecimal updatedBalance = fund.getBalance().add(oldAmount).subtract(newAmount);
            if (updatedBalance.compareTo(BigDecimal.ZERO) < 0) {
                throw new IllegalStateException(
                        "Updated amount would exceed fund balance. Fund balance: " + fund.getBalance());
            }
            fund.setBalance(updatedBalance);
        }

        savingsFundRepository.save(fund);

        event.setAmount(newAmount);
        if (request.getEventDate() != null) {
            event.setEventDate(request.getEventDate());
        }
        if (request.getNote() != null) {
            event.setNote(request.getNote());
        }
        event = savingsEventRepository.save(event);
        return SavingsEventDTO.fromEntity(event);
    }

    private SavingsEventDTO updateReallocationEvent(SavingsEvent event, UpdateSavingsEventRequest request) {
        if (event.getPairedEventId() == null) {
            throw new IllegalStateException("Reallocation event has no paired event — cannot update");
        }
        SavingsEvent paired = savingsEventRepository.findById(event.getPairedEventId())
                .orElseThrow(() -> new EntityNotFoundException("Paired reallocation event not found"));

        // Identify which event is OUT (source) and which is IN (destination)
        SavingsEvent outEvent = event.getEventType() == SavingsEventType.REALLOCATION_OUT ? event : paired;
        SavingsEvent inEvent  = event.getEventType() == SavingsEventType.REALLOCATION_IN  ? event : paired;

        SavingsFund source      = outEvent.getFund();
        SavingsFund destination = inEvent.getFund();
        BigDecimal oldAmount    = outEvent.getAmount();
        BigDecimal newAmount    = request.getAmount();

        // Reverse old amounts, then apply new ones
        BigDecimal newSourceBalance = source.getBalance().add(oldAmount).subtract(newAmount);
        if (newSourceBalance.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalStateException(String.format(
                    "Insufficient balance in source fund \"%s\": available $%.2f after reversal, required $%.2f",
                    source.getName(), source.getBalance().add(oldAmount), newAmount));
        }
        source.setBalance(newSourceBalance);
        BigDecimal newDestinationBalance = destination.getBalance().subtract(oldAmount).add(newAmount);
        if (newDestinationBalance.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalStateException(String.format(
                    "Insufficient balance in destination fund \"%s\": lowering this reallocation to $%.2f would make its balance negative",
                    destination.getName(), newAmount));
        }
        destination.setBalance(newDestinationBalance);

        savingsFundRepository.save(source);
        savingsFundRepository.save(destination);

        outEvent.setAmount(newAmount);
        inEvent.setAmount(newAmount);
        if (request.getEventDate() != null) {
            outEvent.setEventDate(request.getEventDate());
            inEvent.setEventDate(request.getEventDate());
        }
        if (request.getNote() != null) {
            outEvent.setNote(request.getNote());
            inEvent.setNote(request.getNote());
        }
        savingsEventRepository.save(outEvent);
        savingsEventRepository.save(inEvent);

        return SavingsEventDTO.fromEntity(event.getEventType() == SavingsEventType.REALLOCATION_OUT ? outEvent : inEvent);
    }

    @Transactional
    public void deleteEvent(Long id) {
        SavingsEvent event = savingsEventRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Event not found: " + id));

        SavingsEventType type = event.getEventType();

        if (type == SavingsEventType.REALLOCATION_IN || type == SavingsEventType.REALLOCATION_OUT) {
            deleteReallocationPair(event);
            UsageNotes.quietly(() -> UsageNotes.add(UsageAction.FUND_ENTRY_DELETED));
            return;
        }

        if (type != SavingsEventType.DEPOSIT_ALLOCATED && type != SavingsEventType.WITHDRAWAL) {
            throw new IllegalStateException("Cannot delete this event type");
        }

        SavingsFund fund = event.getFund();

        if (type == SavingsEventType.DEPOSIT_ALLOCATED) {
            BigDecimal updatedBalance = fund.getBalance().subtract(event.getAmount());
            if (updatedBalance.compareTo(BigDecimal.ZERO) < 0) {
                throw new IllegalStateException(
                        "Cannot delete deposit: fund balance would go negative");
            }
            fund.setBalance(updatedBalance);
        } else {
            // WITHDRAWAL — reverse it
            fund.setBalance(fund.getBalance().add(event.getAmount()));
        }

        savingsFundRepository.save(fund);
        savingsEventRepository.delete(event);
        UsageNotes.quietly(() -> UsageNotes.add(event.getTransactionRef() != null
                ? UsageAction.FUND_UNLINKED
                : UsageAction.FUND_ENTRY_DELETED));
    }

    private void deleteReallocationPair(SavingsEvent event) {
        if (event.getPairedEventId() == null) {
            throw new IllegalStateException("Reallocation event has no paired event — cannot delete");
        }
        SavingsEvent paired = savingsEventRepository.findById(event.getPairedEventId())
                .orElseThrow(() -> new EntityNotFoundException("Paired reallocation event not found"));

        SavingsEvent outEvent = event.getEventType() == SavingsEventType.REALLOCATION_OUT ? event : paired;
        SavingsEvent inEvent  = event.getEventType() == SavingsEventType.REALLOCATION_IN  ? event : paired;

        SavingsFund source      = outEvent.getFund();
        SavingsFund destination = inEvent.getFund();
        BigDecimal amount       = outEvent.getAmount();

        // Reverse: add back to source, subtract from destination
        source.setBalance(source.getBalance().add(amount));
        BigDecimal newDestBalance = destination.getBalance().subtract(amount);
        if (newDestBalance.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalStateException(String.format(
                    "Cannot delete reallocation: destination fund \"%s\" balance would go negative",
                    destination.getName()));
        }
        destination.setBalance(newDestBalance);

        savingsFundRepository.save(source);
        savingsFundRepository.save(destination);
        savingsEventRepository.delete(outEvent);
        savingsEventRepository.delete(inEvent);
    }

    @Transactional
    public SavingsEventDTO linkTransactionToFund(LinkTransactionToFundRequest request) {
        Transaction transaction = transactionRepository.findById(request.getTransactionId())
                .orElseThrow(() -> new EntityNotFoundException("Transaction not found: " + request.getTransactionId()));

        if (savingsEventRepository.findByTransactionRef(request.getTransactionId()).isPresent()) {
            throw new IllegalStateException("This transaction is already linked to a savings fund event");
        }

        SavingsFund fund = savingsFundRepository.findById(request.getFundId())
                .orElseThrow(() -> new EntityNotFoundException("Fund not found: " + request.getFundId()));
        requireLinkableOn(fund, transaction);

        BigDecimal amount = transaction.getAmount();
        SavingsEventType eventType = request.getEventType();

        if (eventType == SavingsEventType.WITHDRAWAL && fund.getBalance().compareTo(amount) < 0) {
            throw new IllegalStateException(String.format(
                "Insufficient balance in fund \"%s\": available $%.2f, required $%.2f. " +
                "Consider logging a deposit to the fund first.",
                fund.getName(), fund.getBalance(), amount));
        }

        if (eventType == SavingsEventType.DEPOSIT_ALLOCATED) {
            savingsAccountEventRepository.findByTransactionId(request.getTransactionId())
                    .filter(this::isExternalDeposit)
                    .ifPresent(e -> {
                        throw new IllegalStateException(String.format(
                                "Already a deposit to External account \"%s\". It can't also be a fund deposit.",
                                e.getAccount().getName()));
                    });
        }

        // Pool enforcement: same rule as logDeposit and bulkLinkBudgetItem
        if (eventType == SavingsEventType.DEPOSIT_ALLOCATED) {
            BigDecimal currentFundTotal = savingsFundRepository.sumAllActiveFundBalances();
            BigDecimal poolBalance = savingsAccountRepository.sumActiveBalances();
            if (currentFundTotal.add(amount).compareTo(poolBalance) > 0) {
                throw new IllegalStateException(
                        "Deposit would exceed savings pool. Pool balance: " + poolBalance +
                        ", current fund total: " + currentFundTotal +
                        ", deposit amount: " + amount);
            }
        }

        BigDecimal newBalance = eventType == SavingsEventType.DEPOSIT_ALLOCATED
                ? fund.getBalance().add(amount)
                : fund.getBalance().subtract(amount);
        fund.setBalance(newBalance);
        savingsFundRepository.save(fund);

        String note = (request.getNote() != null && !request.getNote().isBlank())
                ? request.getNote()
                : transaction.getMerchant();

        SavingsEvent event = new SavingsEvent();
        event.setFund(fund);
        event.setEventType(eventType);
        event.setAmount(amount);
        event.setEventDate(transaction.getTransactionDate());
        event.setNote(note);
        event.setTransactionRef(transaction.getId());
        event = savingsEventRepository.save(event);

        return SavingsEventDTO.fromEntity(event);
    }

    @Transactional
    public BulkLinkResult bulkLinkBudgetItem(BulkLinkBudgetItemToFundRequest request) {
        SavingsFund fund = savingsFundRepository.findById(request.getFundId())
                .orElseThrow(() -> new EntityNotFoundException("Fund not found: " + request.getFundId()));

        List<Transaction> transactions = (request.getStartDate() != null && request.getEndDate() != null)
                ? transactionRepository.findByBudgetItemIdAndTransactionDateBetweenOrderByTransactionDateAsc(
                        request.getBudgetItemId(), request.getStartDate(), request.getEndDate())
                : transactionRepository.findByBudgetItemIdOrderByTransactionDateDesc(request.getBudgetItemId());

        return performBulkLink(fund, transactions, request.getEventType(), request.getNote());
    }

    /**
     * Links an arbitrary, explicitly-chosen set of transactions (e.g. a multi-select on the
     * Transactions page) rather than everything under one budget item.
     */
    @Transactional
    public BulkLinkResult bulkLinkTransactions(BulkLinkTransactionsToFundRequest request) {
        SavingsFund fund = savingsFundRepository.findById(request.getFundId())
                .orElseThrow(() -> new EntityNotFoundException("Fund not found: " + request.getFundId()));

        List<Transaction> transactions = transactionRepository.findAllById(request.getTransactionIds());
        return performBulkLink(fund, transactions, request.getEventType(), request.getNote());
    }

    /**
     * Shared bulk-link core: skips transactions already linked to any savings fund event,
     * pre-flight-checks withdrawals and pool-ceiling for deposits, then creates one event per
     * remaining transaction. Used by both the budget-item-scoped and explicit-transaction-list
     * bulk-link entry points.
     */
    private BulkLinkResult performBulkLink(SavingsFund fund, List<Transaction> transactions,
                                            SavingsEventType eventType, String note) {
        if (transactions.isEmpty()) {
            return new BulkLinkResult(0, 0, 0, BigDecimal.ZERO);
        }
        transactions.forEach(tx -> requireLinkableOn(fund, tx));

        List<Long> txIds = transactions.stream().map(Transaction::getId).collect(Collectors.toList());
        Set<Long> alreadyLinked = savingsEventRepository.findByTransactionRefIn(txIds)
                .stream()
                .map(SavingsEvent::getTransactionRef)
                .collect(Collectors.toSet());

        List<Transaction> toLink = transactions.stream()
                .filter(tx -> !alreadyLinked.contains(tx.getId()))
                .collect(Collectors.toList());

        int skipped = alreadyLinked.size();

        if (toLink.isEmpty()) {
            return new BulkLinkResult(0, skipped, transactions.size(), BigDecimal.ZERO);
        }

        BigDecimal totalAmount = toLink.stream().map(Transaction::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        // A fund deposit can't also be a deposit to an External account: refuse the whole batch
        if (eventType == SavingsEventType.DEPOSIT_ALLOCATED) {
            long externalDeposits = savingsAccountEventRepository
                    .findByTransactionIdIn(toLink.stream().map(Transaction::getId).collect(Collectors.toList()))
                    .stream()
                    .filter(this::isExternalDeposit)
                    .count();
            if (externalDeposits > 0) {
                throw new IllegalStateException(
                        "Nothing linked: " + externalDeposits + " transaction(s) already a deposit to an " +
                        "External account. They can't also be fund deposits.");
            }
        }

        // Pre-flight balance checks
        if (eventType == SavingsEventType.WITHDRAWAL && fund.getBalance().compareTo(totalAmount) < 0) {
            throw new IllegalStateException(
                    "Insufficient fund balance for bulk withdrawal. " +
                    "Balance: " + fund.getBalance() + ", total: " + totalAmount);
        }
        if (eventType == SavingsEventType.DEPOSIT_ALLOCATED) {
            BigDecimal currentFundTotal = savingsFundRepository.sumAllActiveFundBalances();
            BigDecimal poolBalance = savingsAccountRepository.sumActiveBalances();
            if (currentFundTotal.add(totalAmount).compareTo(poolBalance) > 0) {
                throw new IllegalStateException(
                        "Bulk deposit would exceed savings pool. Pool: " + poolBalance +
                        ", current fund total: " + currentFundTotal + ", deposit total: " + totalAmount);
            }
        }

        String noteTemplate = (note != null && !note.isBlank()) ? note : null;

        for (Transaction tx : toLink) {
            fund.setBalance(eventType == SavingsEventType.DEPOSIT_ALLOCATED
                    ? fund.getBalance().add(tx.getAmount())
                    : fund.getBalance().subtract(tx.getAmount()));

            SavingsEvent event = new SavingsEvent();
            event.setFund(fund);
            event.setEventType(eventType);
            event.setAmount(tx.getAmount());
            event.setEventDate(tx.getTransactionDate());
            event.setNote(noteTemplate != null ? noteTemplate : tx.getMerchant());
            event.setTransactionRef(tx.getId());
            savingsEventRepository.save(event);
        }

        savingsFundRepository.save(fund);

        return new BulkLinkResult(toLink.size(), skipped, transactions.size(), totalAmount);
    }

    private boolean isExternalDeposit(SavingsAccountEvent event) {
        return event.getEventType() == SavingsAccountEventType.DEPOSIT
                && Boolean.TRUE.equals(event.getAccount().getIsExternal());
    }

    private void requireNotClosed(SavingsFund fund) {
        if (fund.isClosed()) {
            throw new IllegalStateException(String.format(
                    "Fund \"%s\" was closed on %s", fund.getName(), fund.getClosedDate()));
        }
    }

    /** A closed fund still accepts transactions dated on or before its closing date, nothing later. */
    private void requireLinkableOn(SavingsFund fund, Transaction tx) {
        if (fund.isClosed() && tx.getTransactionDate().isAfter(fund.getClosedDate())) {
            throw new IllegalStateException(String.format(
                    "Fund \"%s\" was closed on %s; it cannot be linked to a transaction dated %s",
                    fund.getName(), fund.getClosedDate(), tx.getTransactionDate()));
        }
    }

    private SavingsEvent buildEvent(SavingsFund fund, SavingsEventType type,
                                     BigDecimal amount, LocalDate eventDate, String note) {
        SavingsEvent event = new SavingsEvent();
        event.setFund(fund);
        event.setEventType(type);
        event.setAmount(amount);
        event.setEventDate(eventDate);
        event.setNote(note);
        return event;
    }
}
