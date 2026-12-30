package com.example.paymentsim.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.example.paymentsim.repository.LedgerEntryRepository;
import com.example.paymentsim.repository.PaymentRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.Callable;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class PaymentControllerIT {
  @Autowired MockMvc mvc;
  @Autowired ObjectMapper om;
  @Autowired PaymentRepository payments;
  @Autowired LedgerEntryRepository ledger;

  String account(long balance) throws Exception {
    String response = mvc.perform(post("/api/v1/accounts").contentType(MediaType.APPLICATION_JSON)
        .content("{\"ownerName\":\"Test\",\"initialBalanceCents\":" + balance + "}"))
        .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
    return om.readTree(response).get("id").asText();
  }
  String body(String payer, String payee, long amount) {
    return "{\"payerAccountId\":\""+payer+"\",\"payeeAccountId\":\""+payee+"\",\"amountCents\":"+amount+"}";
  }
  JsonNode balance(String id) throws Exception {
    return om.readTree(mvc.perform(get("/api/v1/accounts/"+id)).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString());
  }
  String transfer(String key, String body, int status) throws Exception {
    return mvc.perform(post("/api/v1/payments").header("Idempotency-Key",key)
        .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().is(status))
        .andReturn().getResponse().getContentAsString();
  }
  @Test void duplicateReturnsSamePaymentAndFreshBalances() throws Exception {
    String payer=account(1000), payee=account(0), key=UUID.randomUUID().toString();
    balance(payer); // A read before a write must not leave a cached balance.
    long entries=ledger.count();
    String first=transfer(key,body(payer,payee,300),201);
    assertEquals(first,transfer(key,body(payer,payee,300),201));
    assertEquals(700,balance(payer).get("balanceCents").asLong());
    assertEquals(300,balance(payee).get("balanceCents").asLong());
    assertEquals(entries+2,ledger.count());
    String id=om.readTree(first).get("id").asText();
    mvc.perform(get("/api/v1/payments/"+id)).andExpect(status().isOk())
        .andExpect(jsonPath("status").value("COMPLETED"));
    transfer(key,body(payer,payee,301),409);
  }
  @Test void insufficientFundsRollsBackAndSameKeyCanRetry() throws Exception {
    String payer=account(100),payee=account(0),key=UUID.randomUUID().toString();
    long entries=ledger.count();
    transfer(key,body(payer,payee,200),400);
    assertTrue(payments.findByIdempotencyKey(key).isEmpty());
    assertEquals(entries,ledger.count());
    assertEquals(100,balance(payer).get("balanceCents").asLong());
    mvc.perform(post("/api/v1/accounts/"+payer+"/deposit").contentType(MediaType.APPLICATION_JSON)
        .content("{\"amountCents\":200}")).andExpect(status().isOk());
    transfer(key,body(payer,payee,200),201);
    assertEquals(100,balance(payer).get("balanceCents").asLong());
  }
  @Test void depositAtBalanceLimitFailsWithoutChangingBalance() throws Exception {
    String id = account(Long.MAX_VALUE - 1);
    String path = "/api/v1/accounts/{id}/deposit";
    mvc.perform(post(path, id).contentType(MediaType.APPLICATION_JSON).content("{\"amountCents\":1}"))
        .andExpect(status().isOk());
    mvc.perform(post(path, id).contentType(MediaType.APPLICATION_JSON).content("{\"amountCents\":1}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("message").value("The receiving balance would exceed " + Long.MAX_VALUE + " cents."));
    assertEquals(Long.MAX_VALUE, balance(id).get("balanceCents").asLong());
  }

  @Test void overflowRollsBackBothAccounts() throws Exception {
    String payer=account(100),payee=account(Long.MAX_VALUE),key=UUID.randomUUID().toString();
    String error = transfer(key,body(payer,payee,1),400);
    assertTrue(om.readTree(error).get("message").asText().contains(Long.toString(Long.MAX_VALUE)));
    assertEquals(100,balance(payer).get("balanceCents").asLong());
    assertEquals(Long.MAX_VALUE,balance(payee).get("balanceCents").asLong());
    assertTrue(payments.findByIdempotencyKey(key).isEmpty());
  }
  @Test void validatesHeadersIdentifiersAndBodies() throws Exception {
    String payer=account(100),payee=account(0), b=body(payer,payee,1);
    mvc.perform(post("/api/v1/payments").contentType(MediaType.APPLICATION_JSON).content(b))
        .andExpect(status().isBadRequest());
    transfer(" ",b,400);
    transfer("x".repeat(121),b,400);
    transfer(UUID.randomUUID().toString(),body(payer,payee,0),400);
    transfer(UUID.randomUUID().toString(),body(payer,payer,1),400);
    transfer(UUID.randomUUID().toString(),body(payer,UUID.randomUUID().toString(),1),404);
    transfer(UUID.randomUUID().toString(),"{",400);
    mvc.perform(get("/api/v1/accounts/not-a-uuid")).andExpect(status().isBadRequest());
    mvc.perform(get("/api/v1/accounts/"+UUID.randomUUID())).andExpect(status().isNotFound());
    mvc.perform(post("/api/v1/accounts").contentType(MediaType.APPLICATION_JSON)
        .content("{\"ownerName\":\"\",\"initialBalanceCents\":-1}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("message").value(org.hamcrest.Matchers.containsString("ownerName")))
        .andExpect(jsonPath("message").value(org.hamcrest.Matchers.containsString("initialBalanceCents")));
  }
  @Test void concurrentDuplicateIsDebitedOnce() throws Exception {
    String payer=account(1000),payee=account(0),key=UUID.randomUUID().toString(),b=body(payer,payee,100);
    var pool=Executors.newFixedThreadPool(2);
    try {
      Callable<Integer> call=()->mvc.perform(post("/api/v1/payments").header("Idempotency-Key",key)
          .contentType(MediaType.APPLICATION_JSON).content(b)).andReturn().getResponse().getStatus();
      for (var result:pool.invokeAll(List.of(call,call))) {
        int code=result.get(); assertTrue(code==201 || code==409,"Unexpected HTTP status: "+code);
      }
      transfer(key,b,201);
      assertEquals(900,balance(payer).get("balanceCents").asLong());
      assertEquals(100,balance(payee).get("balanceCents").asLong());
    } finally { pool.shutdownNow(); }
  }

  @Test void rejectsAmbiguousDepositsWithoutChangingBalance() throws Exception {
    String id = account(100);
    for (String input : List.of("{\"amountCents\":1.9}", "{\"amountCents\":1,\"amountCents\":2}",
        "{\"amountCents\":2} {}", "{\"amountCents\":9223372036854775808}")) {
      mvc.perform(post("/api/v1/accounts/{id}/deposit", id)
          .contentType(MediaType.APPLICATION_JSON).content(input))
          .andExpect(status().isBadRequest());
    }
    assertEquals(100, balance(id).get("balanceCents").asLong());
  }

  @Test void preservesHttpErrorsAndAllowedMethods() throws Exception {
    mvc.perform(delete("/api/v1/accounts/{id}", UUID.randomUUID()))
        .andExpect(status().isMethodNotAllowed())
        .andExpect(header().string("Allow", org.hamcrest.Matchers.containsString("GET")));
    mvc.perform(post("/api/v1/accounts").contentType(MediaType.TEXT_PLAIN).content("x"))
        .andExpect(status().isUnsupportedMediaType());
    mvc.perform(get("/api/v1/missing")).andExpect(status().isNotFound());
  }

  @Test void databaseRejectsAnExtraDebit() throws Exception {
    String payer = account(100), payee = account(0);
    String response = transfer(UUID.randomUUID().toString(), body(payer, payee, 10), 201);
    UUID payment = UUID.fromString(om.readTree(response).get("id").asText());
    var duplicate = new com.example.paymentsim.entity.LedgerEntry(UUID.randomUUID(),
        UUID.fromString(payer), payment, com.example.paymentsim.entity.LedgerEntry.Direction.DEBIT, 10);
    assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
        () -> ledger.saveAndFlush(duplicate));
  }

  @Test void ledgerShowsBothSidesOnceAfterReplay() throws Exception {
    String payer = account(100), payee = account(0), key = UUID.randomUUID().toString();
    String payload = body(payer, payee, 60);
    String response = transfer(key, payload, 201);
    transfer(key, payload, 201);
    String route = "/api/v1/payments/{id}/ledger";
    mvc.perform(get(route, om.readTree(response).get("id").asText()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(2))
        .andExpect(jsonPath("$[0].direction").value("DEBIT"))
        .andExpect(jsonPath("$[0].accountId").value(payer))
        .andExpect(jsonPath("$[0].amountCents").value(60))
        .andExpect(jsonPath("$[0].createdAt").isString())
        .andExpect(jsonPath("$[1].direction").value("CREDIT"))
        .andExpect(jsonPath("$[1].accountId").value(payee))
        .andExpect(jsonPath("$[1].amountCents").value(60));
    mvc.perform(get(route, UUID.randomUUID())).andExpect(status().isNotFound());
  }

  @Test void competingPaymentsCannotSpendTheSameFunds() throws Exception {
    String payer = account(100), first = account(0), second = account(0);
    var start = new java.util.concurrent.CyclicBarrier(2);
    var pool = Executors.newFixedThreadPool(2);
    try {
      var results = List.of(first, second).stream().map(recipient -> pool.submit(() -> {
        start.await(5, java.util.concurrent.TimeUnit.SECONDS);
        return mvc.perform(post("/api/v1/payments").header("Idempotency-Key", UUID.randomUUID().toString())
            .contentType(MediaType.APPLICATION_JSON).content(body(payer, recipient, 80)))
            .andReturn().getResponse().getStatus();
      })).toList();
      int successes = 0;
      for (var result : results) {
        int status = result.get(15, java.util.concurrent.TimeUnit.SECONDS);
        if (status == 201) successes++;
        else assertTrue(status == 400 || status == 409, "Unexpected status " + status);
      }
      assertEquals(1, successes);
      assertEquals(20, balance(payer).get("balanceCents").asLong());
      assertEquals(80, balance(first).get("balanceCents").asLong()
          + balance(second).get("balanceCents").asLong());
    } finally {
      pool.shutdownNow();
    }
  }

  @Test void createdResourcesIncludeStableLocations() throws Exception {
    var response = mvc.perform(post("/api/v1/accounts").contentType(MediaType.APPLICATION_JSON)
        .content("{\"ownerName\":\"Location test\",\"initialBalanceCents\":100}"))
        .andExpect(status().isCreated()).andReturn().getResponse();
    String payer = om.readTree(response.getContentAsString()).get("id").asText();
    assertEquals("/api/v1/accounts/" + payer, response.getHeader("Location"));
    String key = UUID.randomUUID().toString(), payload = body(payer, account(0), 50);
    String id = om.readTree(transfer(key, payload, 201)).get("id").asText();
    mvc.perform(post("/api/v1/payments").header("Idempotency-Key", key)
        .contentType(MediaType.APPLICATION_JSON).content(payload))
        .andExpect(status().isCreated())
        .andExpect(header().string("Location", "/api/v1/payments/" + id));
  }

  @Test void accountAndPaymentResponsesPreventStorage() throws Exception {
    mvc.perform(get("/api/v1/accounts/{id}", account(50)))
        .andExpect(status().isOk())
        .andExpect(header().string("Cache-Control", "no-store"));
    mvc.perform(get("/api/v1/payments/{id}", UUID.randomUUID()))
        .andExpect(status().isNotFound())
        .andExpect(header().string("Cache-Control", "no-store"));
  }

  @Test void recentTransfersAreBoundedAndScopedToTheAccount() throws Exception {
    String route = "/api/v1/accounts/{id}/transfers";
    String payer = account(100), payee = account(0);
    mvc.perform(get(route, UUID.randomUUID())).andExpect(status().isNotFound());
    mvc.perform(get(route, payer)).andExpect(status().isOk()).andExpect(content().json("[]"));
    String latest = null;
    for (int amount = 1; amount <= 11; amount++) {
      String result = transfer(UUID.randomUUID().toString(), body(payer, payee, amount), 201);
      latest = om.readTree(result).get("id").asText();
    }
    mvc.perform(get(route, payer)).andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(10))
        .andExpect(jsonPath("$[0].paymentId").value(latest))
        .andExpect(jsonPath("$[0].direction").value("DEBIT"))
        .andExpect(jsonPath("$[9].amountCents").value(2));
    mvc.perform(get(route, payee)).andExpect(status().isOk())
        .andExpect(jsonPath("$[0].paymentId").value(latest))
        .andExpect(jsonPath("$[0].direction").value("CREDIT"));
  }
}
