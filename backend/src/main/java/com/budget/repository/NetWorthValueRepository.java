package com.budget.repository;

import com.budget.model.NetWorthValue;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface NetWorthValueRepository extends JpaRepository<NetWorthValue, Long> {

    List<NetWorthValue> findAllByOrderByValueDateAsc();

    List<NetWorthValue> findByItemIdOrderByValueDateAsc(Long itemId);

    List<NetWorthValue> findByItemIdIn(Collection<Long> itemIds);
}
