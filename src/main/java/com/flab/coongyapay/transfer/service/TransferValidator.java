package com.flab.coongyapay.transfer.service;

import com.flab.coongyapay.common.exception.BusinessException;
import com.flab.coongyapay.common.exception.ErrorCode;
import com.flab.coongyapay.transaction.domain.Transaction;
import com.flab.coongyapay.wallet.domain.Wallet;

import java.math.BigDecimal;

/**
 * 사전 검증(비잠금, best-effort)과 T1 권위 검증이 같은 규칙을 쓰도록 모은다.
 */
final class TransferValidator {

    private TransferValidator() {}

    static void validateBalance(Wallet sender, BigDecimal amount) {
        if (!sender.hasEnoughBalance(amount)) {
            throw new BusinessException(ErrorCode.INSUFFICIENT_BALANCE, sender.getBalance().toBigInteger());
        }
    }

    static void validateDailyLimit(BigDecimal todayTransferred, BigDecimal amount) {
        if (!Transaction.isWithinDailyTransferLimit(todayTransferred, amount)) {
            throw new BusinessException(ErrorCode.DAILY_TRANSFER_LIMIT_EXCEEDED);
        }
    }

    static void validateReceivable(Wallet receiver, BigDecimal inFlightCharge, BigDecimal amount) {
        if (!receiver.isReceivableWithin(inFlightCharge, amount)) {
            throw new BusinessException(ErrorCode.RECEIVER_WALLET_BALANCE_LIMIT_EXCEEDED);
        }
    }
}
