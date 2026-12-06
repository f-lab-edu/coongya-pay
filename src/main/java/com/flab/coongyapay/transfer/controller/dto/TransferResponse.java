package com.flab.coongyapay.transfer.controller.dto;

import com.flab.coongyapay.common.util.NameMasker;
import com.flab.coongyapay.transaction.domain.Transaction;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Getter
@RequiredArgsConstructor
public class TransferResponse {

    private final Long transferId;
    private final String status;
    private final BigDecimal amount;
    private final String remark;
    private final String receiverName;
    private final LocalDateTime completedAt;

    public static TransferResponse of(Transaction transfer, String receiverName) {
        return new TransferResponse(transfer.getId(), transfer.getStatus().name(), transfer.getAmount(), transfer.getRemark(),
                NameMasker.mask(receiverName), transfer.getCompletedAt());
    }
}
