package com.example.paymentsim.repository;

import com.example.paymentsim.entity.LedgerEntry;
import org.springframework.data.jpa.repository.JpaRepository;

import com.example.paymentsim.dto.LedgerEntryResponse;
import java.util.List;
import java.util.UUID;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, UUID> {
  List<LedgerEntryResponse> findByPaymentIdOrderByDirectionDesc(UUID paymentId);
}
