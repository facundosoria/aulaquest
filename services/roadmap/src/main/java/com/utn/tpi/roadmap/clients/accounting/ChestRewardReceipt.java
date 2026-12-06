package com.utn.tpi.roadmap.clients.accounting;

import java.math.BigDecimal;

/**
 * Comprobante de una acreditación confirmada por Accounting.
 * @param ledgerEntryId asiento del crédito
 * @param amount monedas acreditadas
 * @param balanceAfter saldo que dejó ese asiento, no necesariamente el actual
 */
@SuppressWarnings("PMD.CommentSize")
public record ChestRewardReceipt(String ledgerEntryId, BigDecimal amount, BigDecimal balanceAfter) {
}
