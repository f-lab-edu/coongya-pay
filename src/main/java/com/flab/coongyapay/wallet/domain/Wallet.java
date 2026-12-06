package com.flab.coongyapay.wallet.domain;

import lombok.Getter;

import java.math.BigDecimal;

@Getter
public class Wallet {
    public static final BigDecimal MAXIMUM_BALANCE_LIMIT = BigDecimal.valueOf(2_000_000);

    private final Long id;
    private final Long userId;
    private final BigDecimal balance;
    private final long version;

    private Wallet(Long id, Long userId, BigDecimal balance, long version) {
        this.id = id;
        this.userId = userId;
        this.balance = balance;
        this.version = version;
    }

    public static Wallet create(Long userId) {
        return new Wallet(null, userId, BigDecimal.ZERO, 0);
    }

    public static Wallet from(Long id, Long userId, BigDecimal balance, long version) {
        return new Wallet(id, userId, balance, version);
    }

    public boolean isChargeableWithin(BigDecimal inFlight, BigDecimal amount) {
        return isWithinBalanceLimit(inFlight, amount);
    }

    // 송금 수취도 보유 금액을 늘리므로 충전과 같은 보유 한도를 적용한다.
    public boolean isReceivableWithin(BigDecimal inFlightCharge, BigDecimal amount) {
        return isWithinBalanceLimit(inFlightCharge, amount);
    }

    public boolean hasEnoughBalance(BigDecimal amount) {
        return balance.compareTo(amount) >= 0;
    }

    private boolean isWithinBalanceLimit(BigDecimal inFlight, BigDecimal amount) {
        return balance.add(inFlight).add(amount).compareTo(MAXIMUM_BALANCE_LIMIT) <= 0;
    }
}
