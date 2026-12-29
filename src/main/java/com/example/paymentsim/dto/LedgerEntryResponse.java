package com.example.paymentsim.dto;

import com.example.paymentsim.entity.LedgerEntry.Direction;
import java.time.Instant;
import java.util.UUID;

public record LedgerEntryResponse(UUID accountId, Direction direction, long amountCents, Instant createdAt) {}
