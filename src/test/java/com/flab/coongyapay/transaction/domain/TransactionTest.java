package com.flab.coongyapay.transaction.domain;

import com.flab.coongyapay.transaction.enums.TransactionStatus;
import com.flab.coongyapay.transaction.enums.TransactionType;
import com.flab.coongyapay.common.exception.BusinessException;
import com.flab.coongyapay.common.exception.ErrorCode;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

class TransactionTest {

    @Test
    void createCharge_성공하면_CREATED_1원() {
        Transaction chargeTransaction = Transaction.createCharge(1L, 1L, BigDecimal.ONE, "김쿵야");
        Assertions.assertThat(chargeTransaction.getStatus()).isSameAs(TransactionStatus.CREATED);
        Assertions.assertThat(chargeTransaction.getTransactionType()).isSameAs(TransactionType.CHARGE);
        Assertions.assertThat(chargeTransaction.getRemark()).isEqualTo("김쿵야");
        Assertions.assertThat(chargeTransaction.getAmount()).isEqualTo(BigDecimal.ONE);
    }

    @Test
    void createCharge_성공하면_CREATED_2백만원() {
        Transaction chargeTransaction = Transaction.createCharge(1L, 1L, BigDecimal.valueOf(2_000_000), "김쿵야");
        Assertions.assertThat(chargeTransaction.getStatus()).isSameAs(TransactionStatus.CREATED);
        Assertions.assertThat(chargeTransaction.getTransactionType()).isSameAs(TransactionType.CHARGE);
        Assertions.assertThat(chargeTransaction.getRemark()).isEqualTo("김쿵야");
        Assertions.assertThat(chargeTransaction.getAmount()).isEqualTo(BigDecimal.valueOf(2_000_000));
    }

    @Test
    void createCharge_금액_1원_미만이면_INVALID_CHARGE_AMOUNT_던짐() {
        Assertions.assertThatThrownBy(() -> {
            Transaction.createCharge(1L, 1L, BigDecimal.ZERO, "김쿵야");
        }).isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.INVALID_CHARGE_AMOUNT);
    }

    @Test
    void createCharge_금액_2백만원_초과면_INVALID_CHARGE_AMOUNT_던짐() {
        Assertions.assertThatThrownBy(() -> {
            Transaction.createCharge(1L, 1L, BigDecimal.valueOf(2_000_001), "김쿵야");
        }).isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.INVALID_CHARGE_AMOUNT);
    }

    @Test
    void createCharge_금액_소수점_입력시_INVALID_CHARGE_AMOUNT_던짐() {
        Assertions.assertThatThrownBy(() -> {
            Transaction.createCharge(1L, 1L, BigDecimal.valueOf(1.9), "김쿵야");
        }).isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.INVALID_CHARGE_AMOUNT);
    }

    @Test
    void createCharge_remark_길이_7자_초과면_INVALID_REMARK_LENGTH_던짐() {
        Assertions.assertThatThrownBy(() -> {
            Transaction.createCharge(1L, 1L, BigDecimal.ONE, "일이삼사오육칠팔");
        }).isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.INVALID_REMARK_LENGTH);
    }

    @Test
    void createTransfer_성공하면_COMPLETED_TRANSFER() {
        Transaction transfer = Transaction.createTransfer(1L, BigDecimal.valueOf(2_000_000), "쿵야점심");

        Assertions.assertThat(transfer.getStatus()).isSameAs(TransactionStatus.COMPLETED);
        Assertions.assertThat(transfer.getTransactionType()).isSameAs(TransactionType.TRANSFER);
        Assertions.assertThat(transfer.getWalletId()).isEqualTo(1L);
        Assertions.assertThat(transfer.getAccountId()).isNull();
        Assertions.assertThat(transfer.getAmount()).isEqualByComparingTo(BigDecimal.valueOf(2_000_000));
    }

    @Test
    void createTransfer_금액_범위_밖이면_INVALID_TRANSFER_AMOUNT_던짐() {
        Assertions.assertThatThrownBy(() -> Transaction.createTransfer(1L, BigDecimal.ZERO, "쿵야"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.INVALID_TRANSFER_AMOUNT);
        Assertions.assertThatThrownBy(() -> Transaction.createTransfer(1L, BigDecimal.valueOf(2_000_001), "쿵야"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.INVALID_TRANSFER_AMOUNT);
    }

    @Test
    void createTransfer_금액_소수점이면_INVALID_TRANSFER_AMOUNT_던짐() {
        Assertions.assertThatThrownBy(() -> Transaction.createTransfer(1L, new BigDecimal("100.5"), "쿵야"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.INVALID_TRANSFER_AMOUNT);
    }

    @Test
    void createTransfer_적요_8자면_INVALID_REMARK_LENGTH_던짐() {
        Assertions.assertThatThrownBy(() -> Transaction.createTransfer(1L, BigDecimal.ONE, "가나다라마바사아"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.INVALID_REMARK_LENGTH);
    }

    @Test
    void isWithinDailyTransferLimit_오늘_합계와_금액이_1천만원_이하면_허용() {
        Assertions.assertThat(Transaction.isWithinDailyTransferLimit(BigDecimal.valueOf(8_000_000), BigDecimal.valueOf(2_000_000))).isTrue();
        Assertions.assertThat(Transaction.isWithinDailyTransferLimit(BigDecimal.valueOf(8_000_001), BigDecimal.valueOf(2_000_000))).isFalse();
    }

    @Test
    void resolveRemark_미입력이면_이름_앞_7자를_쓴다() {
        Assertions.assertThat(Transaction.resolveRemark(null, "가나다라마바사아자")).isEqualTo("가나다라마바사");
        Assertions.assertThat(Transaction.resolveRemark(" ", "김쿵야")).isEqualTo("김쿵야");
        Assertions.assertThat(Transaction.resolveRemark("점심", "김쿵야")).isEqualTo("점심");
    }
}