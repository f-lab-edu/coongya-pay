package com.flab.coongyapay.transfer.service;

import com.flab.coongyapay.charge.service.ChargeCreditService;
import com.flab.coongyapay.common.exception.BusinessException;
import com.flab.coongyapay.common.exception.ErrorCode;
import com.flab.coongyapay.reconciliation.mapper.ReconciliationMapper;
import com.flab.coongyapay.transaction.domain.Transaction;
import com.flab.coongyapay.transaction.domain.TransactionEntry;
import com.flab.coongyapay.transaction.enums.TransactionStatus;
import com.flab.coongyapay.transaction.repository.TransactionEntryRepository;
import com.flab.coongyapay.transaction.repository.TransactionRepository;
import com.flab.coongyapay.transfer.TransferTestFixture;
import com.flab.coongyapay.transfer.controller.dto.TransferRequest;
import com.flab.coongyapay.user.domain.User;
import com.flab.coongyapay.wallet.domain.Wallet;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

/**
 * 락 경합·원자성은 여러 스레드가 실제로 커밋해야 검증되므로 @Transactional(롤백) 방식이 부적합하다
 * (한 테스트 트랜잭션 안에서는 락이 경합하지 않고 T1 롤백도 관찰할 수 없다) → 비트랜잭션 + 수동 정리.
 */
@SpringBootTest
@Import(TransferTestFixture.class)
class TransferConcurrencyIntegrationTest {

    private static final String SUCCESS = "SUCCESS";

    @Autowired private TransferService transferService;
    @Autowired private ChargeCreditService chargeCreditService;
    @Autowired private TransferTestFixture fixture;
    @Autowired private TransactionRepository transactionRepository;
    @Autowired private TransactionEntryRepository transactionEntryRepository;
    @Autowired private ReconciliationMapper reconciliationMapper;
    @Autowired private JdbcTemplate jdbcTemplate;

    private int balanceViolationsBefore;
    private int versionViolationsBefore;
    private int transferViolationsBefore;

    @BeforeEach
    void setUp() {
        balanceViolationsBefore = reconciliationMapper.countBalanceMismatches(null);
        versionViolationsBefore = reconciliationMapper.countVersionIntegrityViolations(null);
        transferViolationsBefore = reconciliationMapper.countCompletedTransfersWithoutBalancedEntries(null);
    }

    @AfterEach
    void tearDown() {
        // 비트랜잭션 커밋 데이터 정리(공유 Testcontainer 오염 방지). FK 제약 없음 → 순서 무관.
        jdbcTemplate.execute("DELETE FROM transaction_entry");
        jdbcTemplate.execute("DELETE FROM transaction");
        jdbcTemplate.execute("DELETE FROM idempotency_key");
        jdbcTemplate.execute("DELETE FROM user_transfer_pin");
        jdbcTemplate.execute("DELETE FROM user_password");
        jdbcTemplate.execute("DELETE FROM wallet");
        jdbcTemplate.execute("DELETE FROM user");
    }

    @Test
    void 잔액만큼_동시에_두번_송금하면_한건만_성공한다() throws Exception {
        User sender = fixture.signupWithBalance("김쿵야", 10_000);
        User receiver = fixture.signup("샐리박");

        List<String> outcomes = runConcurrently(List.of(
                () -> transfer(sender, receiver, 10_000),
                () -> transfer(sender, receiver, 10_000)));

        Assertions.assertThat(outcomes).containsExactlyInAnyOrder(SUCCESS, ErrorCode.INSUFFICIENT_BALANCE.name());
        Assertions.assertThat(fixture.wallet(sender).getBalance()).isEqualByComparingTo(BigDecimal.ZERO);
        Assertions.assertThat(fixture.wallet(receiver).getBalance()).isEqualByComparingTo(BigDecimal.valueOf(10_000));
        assertNoNewInvariantViolations();
    }

    @Test
    void 서로에게_동시에_송금해도_데드락_없이_모두_성공한다() throws Exception {
        User a = fixture.signupWithBalance("김쿵야", 1_000_000);
        User b = fixture.signupWithBalance("샐리박", 1_000_000);
        int rounds = 10;

        List<Callable<String>> tasks = new ArrayList<>();
        for (int i = 0; i < rounds; i++) {
            tasks.add(() -> transfer(a, b, 1_000));
            tasks.add(() -> transfer(b, a, 1_000));
        }
        List<String> outcomes = runConcurrently(tasks);

        Assertions.assertThat(outcomes).hasSize(rounds * 2).containsOnly(SUCCESS);
        Wallet walletA = fixture.wallet(a);
        Wallet walletB = fixture.wallet(b);
        Assertions.assertThat(walletA.getBalance()).isEqualByComparingTo(BigDecimal.valueOf(1_000_000));
        Assertions.assertThat(walletB.getBalance()).isEqualByComparingTo(BigDecimal.valueOf(1_000_000));
        // 충전 1건 + 송금 DEBIT 10건 + CREDIT 10건
        Assertions.assertThat(walletA.getVersion()).isEqualTo(1 + rounds * 2);
        Assertions.assertThat(walletB.getVersion()).isEqualTo(1 + rounds * 2);
        assertNoNewInvariantViolations();
    }

    @Test
    void 수취인_보유한도_여유분을_두_지급인이_동시에_보내면_한건만_성공한다() throws Exception {
        User receiver = fixture.signupWithBalance("샐리박", 1_900_000);
        User first = fixture.signupWithBalance("김쿵야", 100_000);
        User second = fixture.signupWithBalance("이남남", 100_000);

        List<String> outcomes = runConcurrently(List.of(
                () -> transfer(first, receiver, 100_000),
                () -> transfer(second, receiver, 100_000)));

        Assertions.assertThat(outcomes).containsExactlyInAnyOrder(SUCCESS, ErrorCode.RECEIVER_WALLET_BALANCE_LIMIT_EXCEEDED.name());
        Assertions.assertThat(fixture.wallet(receiver).getBalance()).isEqualByComparingTo(BigDecimal.valueOf(2_000_000));
        assertNoNewInvariantViolations();
    }

    @Test
    void 일일한도_여유분을_동시에_두번_보내면_한건만_성공한다() throws Exception {
        User sender = fixture.signupWithBalance("김쿵야", 2_000_000);
        User receiver = fixture.signup("샐리박");
        Long senderWalletId = fixture.wallet(sender).getId();
        for (int i = 0; i < 4; i++) {
            transactionRepository.saveCompletedTransfer(Transaction.createTransfer(senderWalletId, BigDecimal.valueOf(2_000_000), "이전송금"));
        }
        transactionRepository.saveCompletedTransfer(Transaction.createTransfer(senderWalletId, BigDecimal.valueOf(1_000_000), "이전송금"));

        List<String> outcomes = runConcurrently(List.of(
                () -> transfer(sender, receiver, 1_000_000),
                () -> transfer(sender, receiver, 1_000_000)));

        Assertions.assertThat(outcomes).containsExactlyInAnyOrder(SUCCESS, ErrorCode.DAILY_TRANSFER_LIMIT_EXCEEDED.name());
        Assertions.assertThat(fixture.wallet(sender).getBalance()).isEqualByComparingTo(BigDecimal.valueOf(1_000_000));
    }

    @Test
    void T1_도중_원장_기록이_실패하면_차감_거래_원장이_모두_롤백되고_키를_반환한다() {
        User sender = fixture.signupWithBalance("김쿵야", 100_000);
        User receiver = fixture.signup("샐리박");
        Wallet senderBefore = fixture.wallet(sender);
        Wallet receiverWallet = fixture.wallet(receiver);
        // 수취인 지갑의 다음 순번을 미리 점유해 CREDIT INSERT가 UNIQUE(wallet_id, wallet_sequence)에 걸리게 한다.
        transactionEntryRepository.save(TransactionEntry.credit(Long.MAX_VALUE, receiverWallet.getId(), BigDecimal.ONE,
                BigDecimal.ONE, receiverWallet.getVersion() + 1));
        String key = UUID.randomUUID().toString();

        Assertions.assertThatThrownBy(() -> transferService.transfer(sender, key, request(receiver, 30_000)))
                .isInstanceOf(DataIntegrityViolationException.class);

        Wallet senderAfter = fixture.wallet(sender);
        Assertions.assertThat(senderAfter.getBalance()).isEqualByComparingTo(senderBefore.getBalance());
        Assertions.assertThat(senderAfter.getVersion()).isEqualTo(senderBefore.getVersion());
        Assertions.assertThat(transactionRepository.sumTodayTransferAmountByWalletId(senderBefore.getId()))
                .isEqualByComparingTo(BigDecimal.ZERO);
        Assertions.assertThat(jdbcTemplate.queryForObject(
                "select count(*) from transaction_entry where wallet_id = ? and entry_type = 'DEBIT'",
                Integer.class, senderBefore.getId())).isZero();
        Assertions.assertThat(jdbcTemplate.queryForObject(
                "select count(*) from idempotency_key where user_id = ? and idempotency_key = ?",
                Integer.class, sender.getId(), key)).isZero();
    }

    @Test
    void 같은_지갑에_송금과_충전_적립이_동시에_일어나도_원장_순번이_어긋나지_않는다() throws Exception {
        User sender = fixture.signupWithBalance("김쿵야", 100_000);
        User receiver = fixture.signup("샐리박");
        Wallet receiverWallet = fixture.wallet(receiver);
        Transaction charge = transactionRepository.save(
                Transaction.createCharge(receiverWallet.getId(), null, BigDecimal.valueOf(50_000), "충전"));
        transactionRepository.updateStatus(charge.getId(), TransactionStatus.CREATED, TransactionStatus.DEPOSITING, null);
        long leaseToken = transactionRepository.findLeaseToken(charge.getId());

        List<String> outcomes = runConcurrently(List.of(
                () -> transfer(sender, receiver, 30_000),
                () -> {
                    chargeCreditService.credit(charge.getId(), leaseToken);
                    return SUCCESS;
                }));

        Assertions.assertThat(outcomes).containsOnly(SUCCESS);
        Wallet after = fixture.wallet(receiver);
        Assertions.assertThat(after.getBalance()).isEqualByComparingTo(BigDecimal.valueOf(80_000));
        Assertions.assertThat(after.getVersion()).isEqualTo(2);
        Assertions.assertThat(transactionRepository.findById(charge.getId()).orElseThrow().getStatus())
                .isSameAs(TransactionStatus.COMPLETED);
        assertNoNewInvariantViolations();
    }

    private String transfer(User sender, User receiver, long amount) {
        try {
            transferService.transfer(sender, UUID.randomUUID().toString(), request(receiver, amount));
            return SUCCESS;
        } catch (BusinessException e) {
            return e.getErrorCode().name();
        }
    }

    private TransferRequest request(User receiver, long amount) {
        return new TransferRequest(receiver.getEmail(), BigDecimal.valueOf(amount), null, TransferTestFixture.PIN);
    }

    private List<String> runConcurrently(List<Callable<String>> tasks) throws Exception {
        int threads = Math.min(tasks.size(), 8);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        // close()가 작업 종료까지 기다리므로 @AfterEach 정리가 남은 작업의 DB 쓰기와 겹치지 않는다.
        try (ExecutorService executor = Executors.newFixedThreadPool(threads)) {
            try {
                List<Future<String>> futures = new ArrayList<>();
                for (Callable<String> task : tasks) {
                    futures.add(executor.submit(() -> {
                        ready.countDown();
                        start.await();
                        return task.call();
                    }));
                }
                Assertions.assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
                start.countDown();

                List<String> outcomes = new ArrayList<>();
                for (Future<String> future : futures) {
                    outcomes.add(future.get(30, TimeUnit.SECONDS));
                }
                return outcomes;
            } finally {
                // 실패 경로에서 start.await()에 묶인 작업을 풀지 않으면 close()가 끝나지 않는다.
                start.countDown();
                executor.shutdownNow();
            }
        }
    }

    private void assertNoNewInvariantViolations() {
        Assertions.assertThat(reconciliationMapper.countBalanceMismatches(null)).isEqualTo(balanceViolationsBefore);
        Assertions.assertThat(reconciliationMapper.countVersionIntegrityViolations(null)).isEqualTo(versionViolationsBefore);
        Assertions.assertThat(reconciliationMapper.countCompletedTransfersWithoutBalancedEntries(null)).isEqualTo(transferViolationsBefore);
    }
}
