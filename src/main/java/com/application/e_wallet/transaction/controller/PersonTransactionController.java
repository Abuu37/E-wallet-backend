package com.application.e_wallet.transaction.controller;

import com.application.e_wallet.common.dto.ApiResponse;
import com.application.e_wallet.transaction.dto.PersonTransactionsResponse;
import com.application.e_wallet.transaction.service.PersonTransactionService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

/** Staff open one agent's or one customer's transactions from the Agents and Customers tables. */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class PersonTransactionController {

    private final PersonTransactionService service;

    @GetMapping("/agents/{agentId}/transactions")
    @PreAuthorize("hasAuthority('TRANSACTION_VIEW_ALL')")
    public ResponseEntity<ApiResponse<PersonTransactionsResponse>> agent(@PathVariable UUID agentId) {
        return ResponseEntity.ok(ok("Agent transactions retrieved successfully.", service.forAgent(agentId)));
    }

    @GetMapping("/customers/{customerId}/transactions")
    @PreAuthorize("hasAuthority('TRANSACTION_VIEW_ALL')")
    public ResponseEntity<ApiResponse<PersonTransactionsResponse>> customer(@PathVariable UUID customerId) {
        return ResponseEntity.ok(ok("Customer transactions retrieved successfully.", service.forCustomer(customerId)));
    }

    private static <T> ApiResponse<T> ok(String message, T data) {
        return ApiResponse.<T>builder().timestamp(Instant.now()).status(HttpStatus.OK.value()).message(message).data(data).build();
    }
}
