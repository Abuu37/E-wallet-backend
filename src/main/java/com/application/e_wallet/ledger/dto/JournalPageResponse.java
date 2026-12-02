package com.application.e_wallet.ledger.dto;

import java.util.List;

public record JournalPageResponse(List<JournalEntryResponse> entries, int page, int size, long totalElements, int totalPages) { }
