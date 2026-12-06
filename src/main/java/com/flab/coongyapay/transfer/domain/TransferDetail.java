package com.flab.coongyapay.transfer.domain;

import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 송금 상세 조회 모델. 지급인·수취인은 별도 컬럼 없이 DEBIT/CREDIT 원장의 지갑 소유자로 도출한다.
 */
@Getter
public class TransferDetail {

    private final Long transferId;
    private final String status;
    private final BigDecimal amount;
    private final String remark;
    private final LocalDateTime completedAt;
    private final Long senderUserId;
    private final String senderName;
    private final Long receiverUserId;
    private final String receiverName;

    private TransferDetail(Long transferId, String status, BigDecimal amount, String remark, LocalDateTime completedAt,
                           Long senderUserId, String senderName, Long receiverUserId, String receiverName) {
        this.transferId = transferId;
        this.status = status;
        this.amount = amount;
        this.remark = remark;
        this.completedAt = completedAt;
        this.senderUserId = senderUserId;
        this.senderName = senderName;
        this.receiverUserId = receiverUserId;
        this.receiverName = receiverName;
    }

    public static TransferDetail from(Long transferId, String status, BigDecimal amount, String remark, LocalDateTime completedAt,
                                      Long senderUserId, String senderName, Long receiverUserId, String receiverName) {
        return new TransferDetail(transferId, status, amount, remark, completedAt, senderUserId, senderName, receiverUserId, receiverName);
    }

    public boolean isSentBy(Long userId) {
        return senderUserId.equals(userId);
    }

    public String counterpartyNameFor(Long userId) {
        return isSentBy(userId) ? receiverName : senderName;
    }
}
