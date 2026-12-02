package com.application.e_wallet.ledger.controller;

import com.application.e_wallet.common.dto.ApiResponse;
import com.application.e_wallet.ledger.dto.JournalEntryResponse;
import com.application.e_wallet.ledger.dto.JournalPageResponse;
import com.application.e_wallet.ledger.dto.TrialBalanceResponse;
import com.application.e_wallet.ledger.service.LedgerBookService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.LocalDate;

/** The ledger book: the journal of every posted entry and the trial balance. Read only; entries are posted by money flows. */
@RestController
@RequestMapping("/api/v1/ledger")
@RequiredArgsConstructor
public class LedgerBookController {

    private final LedgerBookService service;

    @GetMapping("/journal")
    @PreAuthorize("hasAuthority('LEDGER_VIEW')")
    public ResponseEntity<ApiResponse<JournalPageResponse>> journal(
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(ok("Journal retrieved successfully.", service.journal(type, q, from, to, page, size)));
    }

    @GetMapping("/journal/{reference}")
    @PreAuthorize("hasAuthority('LEDGER_VIEW')")
    public ResponseEntity<ApiResponse<JournalEntryResponse>> entry(@PathVariable String reference) {
        return ResponseEntity.ok(ok("Journal entry retrieved successfully.", service.entry(reference)));
    }

    @GetMapping("/trial-balance")
    @PreAuthorize("hasAuthority('LEDGER_VIEW')")
    public ResponseEntity<ApiResponse<TrialBalanceResponse>> trialBalance() {
        return ResponseEntity.ok(ok("Trial balance retrieved successfully.", service.trialBalance()));
    }

    private static <T> ApiResponse<T> ok(String message, T data) {
        return ApiResponse.<T>builder().timestamp(Instant.now()).status(HttpStatus.OK.value()).message(message).data(data).build();
    }
}
