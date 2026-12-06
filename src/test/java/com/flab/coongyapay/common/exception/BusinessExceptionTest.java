package com.flab.coongyapay.common.exception;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;

class BusinessExceptionTest {

    @Test
    void 메시지_인자가_없으면_ErrorCode_메시지를_그대로_쓴다() {
        BusinessException exception = new BusinessException(ErrorCode.RECEIVER_NOT_FOUND);

        Assertions.assertThat(exception.getMessage()).isEqualTo("수취인을 찾을 수 없습니다.");
    }

    @Test
    void 잔액_부족_메시지는_천단위_구분자로_잔액을_채운다() {
        BusinessException exception = new BusinessException(ErrorCode.INSUFFICIENT_BALANCE, BigInteger.valueOf(1_234_567));

        Assertions.assertThat(exception.getMessage()).isEqualTo("출금할 수 있는 돈이 1,234,567원이에요.");
    }

    @Test
    void 송금비밀번호_오류_메시지는_누적_실패_횟수를_채운다() {
        BusinessException exception = new BusinessException(ErrorCode.INVALID_TRANSFER_PIN, 2);

        Assertions.assertThat(exception.getMessage()).isEqualTo("송금 비밀번호를 확인해주세요. (2/5회 오류)");
    }

    @Test
    void ErrorResponse는_포맷된_예외_메시지로_만든다() {
        ErrorResponse response = ErrorResponse.from(new BusinessException(ErrorCode.INVALID_TRANSFER_PIN, 3));

        Assertions.assertThat(response.getCode()).isEqualTo("INVALID_TRANSFER_PIN");
        Assertions.assertThat(response.getMessage()).isEqualTo("송금 비밀번호를 확인해주세요. (3/5회 오류)");
    }
}
