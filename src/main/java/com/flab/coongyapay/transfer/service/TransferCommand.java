package com.flab.coongyapay.transfer.service;

import java.math.BigDecimal;

public record TransferCommand(Long senderUserId, Long senderWalletId, Long receiverWalletId, String receiverName,
                              BigDecimal amount, String remark) {
}
