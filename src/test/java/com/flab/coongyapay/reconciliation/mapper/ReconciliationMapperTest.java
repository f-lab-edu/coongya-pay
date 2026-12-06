package com.flab.coongyapay.reconciliation.mapper;

import com.flab.coongyapay.transaction.enums.TransactionEntryType;
import com.flab.coongyapay.transaction.enums.TransactionStatus;
import com.flab.coongyapay.transaction.enums.TransactionType;
import com.flab.coongyapay.transaction.mapper.TransactionEntryMapper;
import com.flab.coongyapay.transaction.mapper.TransactionMapper;
import com.flab.coongyapay.transaction.mapper.dto.TransactionDto;
import com.flab.coongyapay.transaction.mapper.dto.TransactionEntryDto;
import com.flab.coongyapay.wallet.mapper.WalletMapper;
import com.flab.coongyapay.wallet.mapper.dto.WalletDto;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.boot.test.autoconfigure.MybatisTest;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;

@MybatisTest
class ReconciliationMapperTest {

    @Autowired private ReconciliationMapper reconciliationMapper;
    @Autowired private TransactionMapper transactionMapper;
    @Autowired private TransactionEntryMapper transactionEntryMapper;
    @Autowired private WalletMapper walletMapper;

    @Test
    void expireIdleCreatedCharges_유휴_CREATED만_EXPIRED() {
        TransactionDto created = chargeDto(TransactionStatus.CREATED);
        transactionMapper.insert(created);
        TransactionDto withdrawing = chargeDto(TransactionStatus.CREATED);
        transactionMapper.insert(withdrawing);
        transactionMapper.updateStatus(withdrawing.getId(), TransactionStatus.CREATED.name(),
                TransactionStatus.WITHDRAWING.name(), null);

        int expired = reconciliationMapper.expireIdleCreatedCharges(0);

        Assertions.assertThat(expired).isGreaterThanOrEqualTo(1);
        Assertions.assertThat(transactionMapper.findById(created.getId()).orElseThrow().getStatus())
                .isEqualTo(TransactionStatus.EXPIRED.name());
        // WITHDRAWING은 만료되지 않음(출금 위험)
        Assertions.assertThat(transactionMapper.findById(withdrawing.getId()).orElseThrow().getStatus())
                .isEqualTo(TransactionStatus.WITHDRAWING.name());
    }

    @Test
    void countCompletedChargesWithoutSingleCredit_CREDIT없는_COMPLETED충전_탐지() {
        int before = reconciliationMapper.countCompletedChargesWithoutSingleCredit(null);

        TransactionDto completed = chargeDto(TransactionStatus.COMPLETED);
        transactionMapper.insert(completed);

        // CREDIT 원장 없음 → 위반 +1
        Assertions.assertThat(reconciliationMapper.countCompletedChargesWithoutSingleCredit(null) - before)
                .isEqualTo(1);

        // CREDIT 1개 추가 → 위반 해소
        transactionEntryMapper.insert(new TransactionEntryDto(null, completed.getId(), 1L,
                TransactionEntryType.CREDIT.name(), BigDecimal.ONE, BigDecimal.ONE, 1L, null));
        Assertions.assertThat(reconciliationMapper.countCompletedChargesWithoutSingleCredit(null) - before)
                .isEqualTo(0);
    }

    @Test
    void countBalanceMismatches_원장없이_잔액이_0아니면_불일치() {
        int before = reconciliationMapper.countBalanceMismatches(10);

        // 원장이 없는데 잔액 100 → 마지막 balance_after(=0)와 불일치
        walletMapper.insert(new WalletDto(null, uniqueUserId(), BigDecimal.valueOf(100), 0));

        Assertions.assertThat(reconciliationMapper.countBalanceMismatches(10) - before).isEqualTo(1);
    }

    @Test
    void countCompletedTransfersWithoutBalancedEntries_DEBIT_CREDIT_쌍이_맞아야_정상() {
        int before = reconciliationMapper.countCompletedTransfersWithoutBalancedEntries(null);
        long senderWalletId = uniqueUserId();
        long receiverWalletId = senderWalletId + 1;
        BigDecimal amount = BigDecimal.valueOf(5_000);

        TransactionDto transfer = new TransactionDto(null, senderWalletId, null, TransactionType.TRANSFER.name(), null,
                amount, TransactionStatus.COMPLETED.name(), "쿵야", null, null, null);
        transactionMapper.insertCompletedTransfer(transfer);

        // 원장 없음 → 위반
        Assertions.assertThat(reconciliationMapper.countCompletedTransfersWithoutBalancedEntries(null) - before).isEqualTo(1);

        // DEBIT만 있음 → 여전히 위반
        transactionEntryMapper.insert(new TransactionEntryDto(null, transfer.getId(), senderWalletId,
                TransactionEntryType.DEBIT.name(), amount, BigDecimal.ZERO, 1L, null));
        Assertions.assertThat(reconciliationMapper.countCompletedTransfersWithoutBalancedEntries(null) - before).isEqualTo(1);

        // 수취인 지갑 CREDIT 추가 → 해소
        transactionEntryMapper.insert(new TransactionEntryDto(null, transfer.getId(), receiverWalletId,
                TransactionEntryType.CREDIT.name(), amount, amount, 1L, null));
        Assertions.assertThat(reconciliationMapper.countCompletedTransfersWithoutBalancedEntries(null) - before).isEqualTo(0);
    }

    @Test
    void countCompletedTransfersWithoutBalancedEntries_원장_금액이_거래금액과_다르면_위반() {
        int before = reconciliationMapper.countCompletedTransfersWithoutBalancedEntries(null);
        long senderWalletId = uniqueUserId();

        TransactionDto transfer = new TransactionDto(null, senderWalletId, null, TransactionType.TRANSFER.name(), null,
                BigDecimal.valueOf(5_000), TransactionStatus.COMPLETED.name(), "쿵야", null, null, null);
        transactionMapper.insertCompletedTransfer(transfer);
        transactionEntryMapper.insert(new TransactionEntryDto(null, transfer.getId(), senderWalletId,
                TransactionEntryType.DEBIT.name(), BigDecimal.valueOf(5_000), BigDecimal.ZERO, 1L, null));
        transactionEntryMapper.insert(new TransactionEntryDto(null, transfer.getId(), senderWalletId + 1,
                TransactionEntryType.CREDIT.name(), BigDecimal.valueOf(4_000), BigDecimal.valueOf(4_000), 1L, null));

        Assertions.assertThat(reconciliationMapper.countCompletedTransfersWithoutBalancedEntries(null) - before).isEqualTo(1);
    }

    private TransactionDto chargeDto(TransactionStatus status) {
        return new TransactionDto(null, 1L, 1L, TransactionType.CHARGE.name(), null,
                BigDecimal.ONE, status.name(), "쿵야", null, null, null);
    }

    private Long uniqueUserId() {
        return System.nanoTime() % 1_000_000_000L;
    }
}
