package com.budget.service;

import com.budget.dto.NetWorthDTO;
import com.budget.dto.NetWorthItemRequest;
import com.budget.dto.SaveNetWorthValuesRequest;
import com.budget.model.NetWorthItem;
import com.budget.model.NetWorthValue;
import com.budget.model.SavingsAccount;
import com.budget.repository.NetWorthItemRepository;
import com.budget.repository.NetWorthValueRepository;
import com.budget.repository.SavingsAccountRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.Month;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** The list of what the household owns and owes, and its dated values. */
@Service
@RequiredArgsConstructor
public class NetWorthService {

    private static final int MAX_NAME_LENGTH = 100;
    private static final int MAX_VALUES = 500;
    private static final LocalDate EARLIEST_DATE = LocalDate.of(1900, 1, 1);
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("9999999999.99");

    private final NetWorthItemRepository itemRepository;
    private final NetWorthValueRepository valueRepository;
    private final SavingsAccountRepository savingsAccountRepository;

    private record ItemDate(Long itemId, LocalDate date) {}

    @Transactional(readOnly = true)
    public NetWorthDTO getNetWorth() {
        return list();
    }

    @Transactional
    public NetWorthDTO.ItemDTO addItem(NetWorthItemRequest request) {
        NetWorthItem item = new NetWorthItem();
        apply(item, request);
        return toDTO(itemRepository.save(item), List.of());
    }

    @Transactional
    public NetWorthDTO.ItemDTO updateItem(Long id, NetWorthItemRequest request) {
        NetWorthItem item = find(id);
        apply(item, request);
        return toDTO(itemRepository.save(item), valueRepository.findByItemIdOrderByValueDateAsc(id));
    }

    @Transactional
    public void deleteItem(Long id) {
        // The database deletes its values
        itemRepository.delete(find(id));
    }

    /** All or nothing: every entry is checked before the first one is written. */
    @Transactional
    public NetWorthDTO saveValues(SaveNetWorthValuesRequest request) {
        List<SaveNetWorthValuesRequest.Value> entries = request.getValues();
        if (entries == null || entries.isEmpty() || entries.stream().anyMatch(Objects::isNull)) {
            throw new IllegalStateException("Nothing to save.");
        }
        if (entries.size() > MAX_VALUES) {
            throw new IllegalStateException("Too many values.");
        }

        Set<Long> itemIds = entries.stream()
                .map(SaveNetWorthValuesRequest.Value::getItemId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        // The lock comes first, so the values read below are the current ones
        Map<Long, NetWorthItem> items = itemRepository.findAllForUpdate(itemIds).stream()
                .collect(Collectors.toMap(NetWorthItem::getId, Function.identity()));

        LocalDate today = LocalDate.now();
        Map<ItemDate, BigDecimal> changes = new HashMap<>();
        for (SaveNetWorthValuesRequest.Value entry : entries) {
            NetWorthItem item = items.get(entry.getItemId());
            if (item == null) {
                throw notFound(entry.getItemId());
            }
            LocalDate date = entry.getDate();
            if (date == null || date.isBefore(EARLIEST_DATE) || date.isAfter(today)) {
                throw new IllegalStateException("Choose a date from 1900 up to today.");
            }
            BigDecimal amount = entry.getAmount();
            if (amount != null && (amount.signum() < 0 || amount.compareTo(MAX_AMOUNT) > 0
                    || amount.stripTrailingZeros().scale() > 2)) {
                throw new IllegalStateException(
                        "\"" + item.getName() + "\": enter 0 or more, with at most 2 decimals.");
            }
            ItemDate key = new ItemDate(item.getId(), storedDate(date));
            if (changes.containsKey(key)) {
                throw new IllegalStateException("\"" + item.getName() + "\" has two values for the same date.");
            }
            changes.put(key, amount == null ? null : amount.setScale(2, RoundingMode.UNNECESSARY));
        }

        Map<ItemDate, NetWorthValue> stored = valueRepository.findByItemIdIn(itemIds).stream()
                .collect(Collectors.toMap(v -> new ItemDate(v.getItemId(), v.getValueDate()), Function.identity()));
        changes.forEach((key, amount) -> {
            NetWorthValue value = stored.get(key);
            if (amount == null) {
                if (value != null) {
                    valueRepository.delete(value);
                }
            } else if (value != null) {
                value.setAmount(amount);
            } else {
                valueRepository.save(new NetWorthValue(null, key.itemId(), key.date(), amount));
            }
        });
        valueRepository.flush();
        return list();
    }

    /** January 1 is stored as December 31 before it, so one year's end is always the next year's start. */
    private static LocalDate storedDate(LocalDate date) {
        return date.getMonth() == Month.JANUARY && date.getDayOfMonth() == 1 ? date.minusDays(1) : date;
    }

    private NetWorthDTO list() {
        List<NetWorthItem> items = itemRepository.findAllByOrderByOwedAscIdAsc();
        Map<Long, List<NetWorthValue>> values = valueRepository.findAllByOrderByValueDateAsc().stream()
                .collect(Collectors.groupingBy(NetWorthValue::getItemId));

        Set<String> taken = items.stream().map(i -> comparable(i.getName())).collect(Collectors.toSet());
        List<String> suggestions = new ArrayList<>();
        Set<String> suggested = new HashSet<>();
        for (SavingsAccount account : savingsAccountRepository.findAllByIsActiveTrueOrderByNameAsc()) {
            String name = comparable(account.getName());
            if (Boolean.TRUE.equals(account.getIsExternal()) && !taken.contains(name) && suggested.add(name)) {
                suggestions.add(account.getName().trim());
            }
        }

        return new NetWorthDTO(LocalDate.now(),
                items.stream().map(i -> toDTO(i, values.getOrDefault(i.getId(), List.of()))).toList(),
                suggestions);
    }

    private void apply(NetWorthItem item, NetWorthItemRequest request) {
        String name = request.getName() == null ? "" : request.getName().trim();
        if (name.isEmpty()) {
            throw new IllegalStateException("Enter a name.");
        }
        if (name.length() > MAX_NAME_LENGTH) {
            throw new IllegalStateException("Use at most " + MAX_NAME_LENGTH + " characters.");
        }
        boolean used = itemRepository.findAll().stream()
                .anyMatch(other -> !other.getId().equals(item.getId())
                        && comparable(other.getName()).equals(comparable(name)));
        if (used) {
            throw new IllegalStateException("\"" + name + "\" is already in the list.");
        }
        if (request.getOwed() == null) {
            throw new IllegalStateException("Choose own or owe.");
        }
        item.setName(name);
        item.setOwed(request.getOwed());
    }

    private static String comparable(String name) {
        return name.trim().toLowerCase();
    }

    private NetWorthItem find(Long id) {
        return itemRepository.findById(id).orElseThrow(() -> notFound(id));
    }

    private static EntityNotFoundException notFound(Long id) {
        return new EntityNotFoundException("Net worth item not found: " + id);
    }

    private static NetWorthDTO.ItemDTO toDTO(NetWorthItem item, List<NetWorthValue> values) {
        return new NetWorthDTO.ItemDTO(item.getId(), item.getName(), item.getOwed(), values.stream()
                .map(v -> new NetWorthDTO.ValueDTO(v.getValueDate(), v.getAmount()))
                .toList());
    }
}
