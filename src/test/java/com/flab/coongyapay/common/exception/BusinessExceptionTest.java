package com.flab.coongyapay.common.exception;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;

class BusinessExceptionTest {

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
