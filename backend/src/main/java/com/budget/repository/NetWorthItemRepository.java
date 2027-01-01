package com.budget.repository;

import com.budget.model.NetWorthItem;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface NetWorthItemRepository extends JpaRepository<NetWorthItem, Long> {

    /** Owned items first, then owed, each by id. */
    List<NetWorthItem> findAllByOrderByOwedAscIdAsc();

    /** Locks the items until the transaction ends, so two saves of one item wait for each other. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT i FROM NetWorthItem i WHERE i.id IN :ids ORDER BY i.id")
    List<NetWorthItem> findAllForUpdate(@Param("ids") Collection<Long> ids);
}
