package com.application.e_wallet.payment.plaid.repository;

import com.application.e_wallet.payment.plaid.entity.PlaidWebhookEventEntity;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface PlaidWebhookEventRepository extends JpaRepository<PlaidWebhookEventEntity, UUID> {

    boolean existsByBodySha256(String bodySha256);
}
