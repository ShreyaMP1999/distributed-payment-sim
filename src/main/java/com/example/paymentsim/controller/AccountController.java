package com.example.paymentsim.controller;

import com.example.paymentsim.dto.*;
import com.example.paymentsim.service.AccountService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import java.net.URI;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/accounts")
public class AccountController {

  private final AccountService accountService;

  public AccountController(AccountService accountService) {
    this.accountService = accountService;
  }

  @PostMapping
  public ResponseEntity<AccountResponse> create(@Valid @RequestBody CreateAccountRequest req) {
    var result = accountService.create(req);
    return ResponseEntity.created(URI.create("/api/v1/accounts/" + result.id())).body(result);
  }

  @GetMapping("/{id}/transfers")
  public List<AccountTransfer> recentTransfers(@PathVariable UUID id) {
    return accountService.recentTransfers(id);
  }

  @GetMapping("/{id}")
  public AccountResponse get(@PathVariable UUID id) {
    return accountService.get(id);
  }

  @PostMapping("/{id}/deposit")
  public AccountResponse deposit(@PathVariable UUID id, @Valid @RequestBody DepositRequest req) {
    return accountService.deposit(id, req);
  }
}
