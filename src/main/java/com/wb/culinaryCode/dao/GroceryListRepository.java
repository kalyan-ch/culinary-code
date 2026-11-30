package com.wb.culinaryCode.dao;

import com.wb.culinaryCode.model.grocery.GroceryList;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface GroceryListRepository extends JpaRepository<GroceryList, UUID> {

    /** Empty when the list is missing or someone else's — the caller can't tell which. */
    Optional<GroceryList> findByIdAndUserId(UUID id, UUID userId);

    List<GroceryList> findByUserIdOrderByCreatedAtDesc(UUID userId);
}
