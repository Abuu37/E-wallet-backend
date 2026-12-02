package com.application.e_wallet.statement.controller;

import com.application.e_wallet.common.dto.ApiResponse;
import com.application.e_wallet.security.jwt.AuthenticatedUser;
import com.application.e_wallet.statement.dto.TransactionStatementResponse;
import com.application.e_wallet.statement.service.StatementService;
import com.application.e_wallet.treasury.dto.StatementResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.LocalDate;

/** Bank-style statements: the history of a wallet, and the statement of a single transaction. */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class StatementController {

    private final StatementService service;

    /** My wallet's statement for a period. Agents choose account=FLOAT (default) or COMMISSION. */
    @GetMapping("/statements/me")
    @PreAuthorize("hasAnyAuthority('TRANSACTION_VIEW_OWN', 'TRANSACTION_VIEW_ALL')")
    public ResponseEntity<ApiResponse<StatementResponse>> mine(
            @RequestParam(required = false) String account,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            Authentication authentication) {
        AuthenticatedUser principal = (AuthenticatedUser) authentication.getPrincipal();
        return ResponseEntity.ok(ok("Statement retrieved successfully.", service.mine(principal.userId(), account, from, to)));
    }

    /** Staff: the statement of any wallet by account number. */
    @GetMapping("/statements/accounts/{accountNumber}")
    @PreAuthorize("hasAuthority('TRANSACTION_VIEW_ALL')")
    public ResponseEntity<ApiResponse<StatementResponse>> account(
            @PathVariable String accountNumber,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ResponseEntity.ok(ok("Statement retrieved successfully.", service.forAccount(accountNumber, from, to)));
    }

    /** One transaction's statement. Customers and agents see their own; staff see any. */
    @GetMapping("/transactions/{referenceNo}/statement")
    @PreAuthorize("hasAnyAuthority('TRANSACTION_VIEW_ALL', 'TRANSACTION_VIEW_DETAILS')")
    public ResponseEntity<ApiResponse<TransactionStatementResponse>> transaction(@PathVariable String referenceNo, Authentication authentication) {
        AuthenticatedUser principal = (AuthenticatedUser) authentication.getPrincipal();
        boolean staff = authentication.getAuthorities().stream().map(GrantedAuthority::getAuthority).anyMatch("TRANSACTION_VIEW_ALL"::equals);
        return ResponseEntity.ok(ok("Transaction statement retrieved successfully.", service.transaction(principal.userId(), staff, referenceNo)));
    }

    private static <T> ApiResponse<T> ok(String message, T data) {
        return ApiResponse.<T>builder().timestamp(Instant.now()).status(HttpStatus.OK.value()).message(message).data(data).build();
    }
}
