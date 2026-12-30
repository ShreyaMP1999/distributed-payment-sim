package com.example.paymentsim.controller;

import com.example.paymentsim.dto.CreatePaymentRequest;
import com.example.paymentsim.dto.PaymentResponse;
import com.example.paymentsim.exception.BadRequestException;
import com.example.paymentsim.service.PaymentService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import java.net.URI;
import org.springframework.web.bind.annotation.*;

import com.example.paymentsim.dto.LedgerEntryResponse;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/payments")
public class PaymentController {

  private final PaymentService paymentService;

  public PaymentController(PaymentService paymentService) {
    this.paymentService = paymentService;
  }

  @PostMapping
  public ResponseEntity<PaymentResponse> create(
      @RequestHeader(value = "Idempotency-Key", required = true) String idempotencyKey,
      @Valid @RequestBody CreatePaymentRequest req
  ) {
    if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.trim().length() > 120) {
      throw new BadRequestException("Idempotency-Key must contain 1 to 120 characters");
    }
    var result = paymentService.create(idempotencyKey.trim(), req);
    return ResponseEntity.created(URI.create("/api/v1/payments/" + result.id())).body(result);
  }

  @GetMapping("/{id}/ledger")
  public List<LedgerEntryResponse> ledger(@PathVariable UUID id) {
    return paymentService.ledger(id);
  }

  @GetMapping("/{id}")
  public PaymentResponse get(@PathVariable UUID id) {
    return paymentService.get(id);
  }
}

