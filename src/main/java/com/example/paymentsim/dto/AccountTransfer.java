package com.example.paymentsim.dto;

import com.example.paymentsim.entity.LedgerEntry.Direction;
import java.time.Instant;
import java.util.UUID;

public record AccountTransfer(UUID paymentId, Direction direction, long amountCents, Instant createdAt) {}
