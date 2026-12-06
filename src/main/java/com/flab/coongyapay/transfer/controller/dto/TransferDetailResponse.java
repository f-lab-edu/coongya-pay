package com.flab.coongyapay.transfer.controller.dto;

import com.flab.coongyapay.common.util.NameMasker;
import com.flab.coongyapay.transfer.domain.TransferDetail;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Getter
@RequiredArgsConstructor
public class TransferDetailResponse {

    private static final String SENT = "SENT";
    private static final String RECEIVED = "RECEIVED";

    private final Long transferId;
    private final String status;
    private final String direction;
    private final String counterpartyName;
    private final BigDecimal amount;
    private final String remark;
    private final LocalDateTime completedAt;

    public static TransferDetailResponse of(TransferDetail detail, Long viewerUserId) {
        return new TransferDetailResponse(detail.getTransferId(), detail.getStatus(),
                detail.isSentBy(viewerUserId) ? SENT : RECEIVED,
                NameMasker.mask(detail.counterpartyNameFor(viewerUserId)),
                detail.getAmount(), detail.getRemark(), detail.getCompletedAt());
    }
}
