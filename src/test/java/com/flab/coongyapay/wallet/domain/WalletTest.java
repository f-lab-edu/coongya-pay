package com.flab.coongyapay.wallet.domain;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

class WalletTest {

    @Test
    void 잔액이_금액_이상이면_출금_가능하다() {
        Wallet wallet = Wallet.from(1L, 1L, BigDecimal.valueOf(10_000), 0);

        Assertions.assertThat(wallet.hasEnoughBalance(BigDecimal.valueOf(10_000))).isTrue();
        Assertions.assertThat(wallet.hasEnoughBalance(BigDecimal.valueOf(10_001))).isFalse();
    }

    @Test
    void 잔액_진행중_충전_송금액_합이_보유한도_이하면_수취_가능하다() {
        Wallet wallet = Wallet.from(1L, 1L, BigDecimal.valueOf(1_000_000), 0);

        Assertions.assertThat(wallet.isReceivableWithin(BigDecimal.valueOf(900_000), BigDecimal.valueOf(100_000))).isTrue();
        Assertions.assertThat(wallet.isReceivableWithin(BigDecimal.valueOf(900_000), BigDecimal.valueOf(100_001))).isFalse();
    }
}
