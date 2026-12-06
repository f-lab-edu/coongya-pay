package com.flab.coongyapay.transaction.domain;

import com.flab.coongyapay.transaction.enums.TransactionFailureReason;
import com.flab.coongyapay.transaction.enums.TransactionStatus;
import com.flab.coongyapay.transaction.enums.TransactionType;
import com.flab.coongyapay.common.exception.BusinessException;
import com.flab.coongyapay.common.exception.ErrorCode;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Getter
public class Transaction {

    public static final BigDecimal MINIMUM_CHARGE_AMOUNT_LIMIT = BigDecimal.ONE;
    public static final BigDecimal MAXIMUM_CHARGE_AMOUNT_LIMIT = BigDecimal.valueOf(2_000_000);
    public static final BigDecimal MINIMUM_TRANSFER_AMOUNT_LIMIT = BigDecimal.ONE;
    public static final BigDecimal MAXIMUM_TRANSFER_AMOUNT_LIMIT = BigDecimal.valueOf(2_000_000);
    public static final BigDecimal DAILY_TRANSFER_AMOUNT_LIMIT = BigDecimal.valueOf(10_000_000);
    public static final int MAXIMUM_REMARK_LENGTH = 7;

    private final Long id;
    private final Long walletId;
    private final Long accountId;
    private final TransactionType transactionType;
    private final Long parentTransactionId;
    private final BigDecimal amount;
    private final TransactionStatus status;
    private final String remark;
    private final TransactionFailureReason failureReason;
    private final LocalDateTime createdAt;
    private final LocalDateTime completedAt;

    private Transaction(Long id, Long walletId, Long accountId, TransactionType transactionType, Long parentTransactionId, BigDecimal amount, TransactionStatus status, String remark, TransactionFailureReason failureReason, LocalDateTime createdAt, LocalDateTime completedAt) {
        this.id = id;
        this.walletId = walletId;
        this.accountId = accountId;
        this.transactionType = transactionType;
        this.parentTransactionId = parentTransactionId;
        this.amount = amount;
        this.status = status;
        this.remark = remark;
        this.failureReason = failureReason;
        this.createdAt = createdAt;
        this.completedAt = completedAt;
    }

    public static Transaction createCharge(Long walletId, Long accountId, BigDecimal amount, String remark) {
        if (amount == null || amount.compareTo(MINIMUM_CHARGE_AMOUNT_LIMIT) < 0 || amount.compareTo(MAXIMUM_CHARGE_AMOUNT_LIMIT) > 0
            || amount.stripTrailingZeros().scale() > 0) {
            throw new BusinessException(ErrorCode.INVALID_CHARGE_AMOUNT);
        }

        if (remark == null || remark.isBlank() || remark.length() > MAXIMUM_REMARK_LENGTH) {
            throw new BusinessException(ErrorCode.INVALID_REMARK_LENGTH);
        }

        return new Transaction(null, walletId, accountId, TransactionType.CHARGE, null, amount, TransactionStatus.CREATED, remark, null, null, null);
    }

    /**
     * P2P 송금 거래 생성. 차감·적립·원장 기록이 한 로컬 트랜잭션에서 끝나므로 중간 상태 없이 COMPLETED로만 존재한다.
     */
    public static Transaction createTransfer(Long senderWalletId, BigDecimal amount, String remark) {
        if (amount == null || amount.compareTo(MINIMUM_TRANSFER_AMOUNT_LIMIT) < 0 || amount.compareTo(MAXIMUM_TRANSFER_AMOUNT_LIMIT) > 0
            || amount.stripTrailingZeros().scale() > 0) {
            throw new BusinessException(ErrorCode.INVALID_TRANSFER_AMOUNT);
        }

        if (remark == null || remark.isBlank() || remark.length() > MAXIMUM_REMARK_LENGTH) {
            throw new BusinessException(ErrorCode.INVALID_REMARK_LENGTH);
        }

        return new Transaction(null, senderWalletId, null, TransactionType.TRANSFER, null, amount, TransactionStatus.COMPLETED, remark, null, null, null);
    }

    public static boolean isWithinDailyTransferLimit(BigDecimal todayTransferred, BigDecimal amount) {
        return todayTransferred.add(amount).compareTo(DAILY_TRANSFER_AMOUNT_LIMIT) <= 0;
    }

    // 적요 미입력 시 거래 당사자 이름 앞 7자를 기본값으로 쓴다.
    public static String resolveRemark(String remark, String fallbackName) {
        if (remark == null || remark.isBlank()) {
            return fallbackName.substring(0, Math.min(fallbackName.length(), MAXIMUM_REMARK_LENGTH));
        }
        return remark;
    }

    /**
     * 보상(환불) 거래 생성. 원거래(parentTransactionId)에 1:1로 매달리며,
     * transaction 테이블의 UNIQUE(parent_transaction_id)가 이중 보상을 차단한다.
     */
    public static Transaction createCompensation(Long walletId, Long accountId, BigDecimal amount, Long parentTransactionId) {
        return new Transaction(null, walletId, accountId, TransactionType.COMPENSATION, parentTransactionId, amount,
                TransactionStatus.CREATED, null, null, null, null);
    }

    public static Transaction from(Long id, Long walletId, Long accountId, TransactionType transactionType, Long parentTransactionId,
                                   BigDecimal amount, TransactionStatus status, String remark,
                                   TransactionFailureReason failureReason, LocalDateTime createdAt,
                                   LocalDateTime completedAt) {
        return new Transaction(id, walletId, accountId, transactionType, parentTransactionId, amount, status, remark, failureReason, createdAt, completedAt);
    }

    public boolean isCharge() {
        return transactionType == TransactionType.CHARGE;
    }
}
