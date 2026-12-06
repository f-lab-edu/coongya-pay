package com.flab.coongyapay.transfer.service;

import com.flab.coongyapay.common.exception.BusinessException;
import com.flab.coongyapay.common.exception.ErrorCode;
import com.flab.coongyapay.idempotency.service.IdempotencyService;
import com.flab.coongyapay.transaction.domain.Transaction;
import com.flab.coongyapay.transaction.domain.TransactionEntry;
import com.flab.coongyapay.transaction.repository.TransactionEntryRepository;
import com.flab.coongyapay.transaction.repository.TransactionRepository;
import com.flab.coongyapay.transfer.controller.dto.TransferResponse;
import com.flab.coongyapay.wallet.domain.Wallet;
import com.flab.coongyapay.wallet.repository.WalletRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;

/**
 * 송금 T1. 두 지갑 락 → 권위 검증 → 거래·원장 DEBIT/CREDIT·잔액 갱신 → 멱등키 마감을 하나의 로컬 트랜잭션으로 처리한다.
 *
 * READ_COMMITTED: 일일 한도·진행 중 충전 SUM은 비잠금 읽기다. RR이면 첫 비잠금 읽기 시점 스냅샷에 묶여
 * 락 앞에 조회가 끼어드는 순간 동시 커밋분을 과소집계한다. RC는 문장마다 최신 커밋을 본다.
 * timeout: 기본 innodb_lock_wait_timeout(50초) 동안 핫 지갑 대기가 스레드·커넥션을 붙잡지 않게 빨리 실패시킨다.
 */
@Service
@RequiredArgsConstructor
public class TransferTransaction {

    private static final int LOCK_TIMEOUT_SECONDS = 3;

    private final WalletRepository walletRepository;
    private final TransactionRepository transactionRepository;
    private final TransactionEntryRepository transactionEntryRepository;
    private final IdempotencyService idempotencyService;
    private final ObjectMapper objectMapper;

    @Transactional(isolation = Isolation.READ_COMMITTED, timeout = LOCK_TIMEOUT_SECONDS)
    public TransferResponse commit(TransferCommand command, String endpoint, String idempotencyKey, Long leaseToken) {
        BigDecimal amount = command.amount();

        // 1. 두 지갑을 id 오름차순으로 비관적 락 (A→B, B→A 동시 송금의 순환 대기 제거)
        boolean senderFirst = command.senderWalletId() < command.receiverWalletId();
        Wallet firstLocked = lockWallet(senderFirst ? command.senderWalletId() : command.receiverWalletId());
        Wallet secondLocked = lockWallet(senderFirst ? command.receiverWalletId() : command.senderWalletId());
        Wallet sender = senderFirst ? firstLocked : secondLocked;
        Wallet receiver = senderFirst ? secondLocked : firstLocked;

        // 2. 권위 검증 (락 보유)
        TransferValidator.validateBalance(sender, amount);
        TransferValidator.validateDailyLimit(transactionRepository.sumTodayTransferAmountByWalletId(sender.getId()), amount);
        TransferValidator.validateReceivable(receiver, transactionRepository.sumInFlightChargeByWalletId(receiver.getId()), amount);

        // 3. 거래 기록 (COMPLETED로만 존재)
        Transaction transfer = transactionRepository.saveCompletedTransfer(
                Transaction.createTransfer(sender.getId(), amount, command.remark()));

        // 4. 원장 DEBIT/CREDIT append (wallet_sequence = version + 1) + 잔액/버전 갱신
        BigDecimal senderBalanceAfter = sender.getBalance().subtract(amount);
        long senderSequence = sender.getVersion() + 1;
        BigDecimal receiverBalanceAfter = receiver.getBalance().add(amount);
        long receiverSequence = receiver.getVersion() + 1;

        transactionEntryRepository.save(
                TransactionEntry.debit(transfer.getId(), sender.getId(), amount, senderBalanceAfter, senderSequence));
        transactionEntryRepository.save(
                TransactionEntry.credit(transfer.getId(), receiver.getId(), amount, receiverBalanceAfter, receiverSequence));
        walletRepository.updateBalanceAndVersion(sender.getId(), senderBalanceAfter, senderSequence);
        walletRepository.updateBalanceAndVersion(receiver.getId(), receiverBalanceAfter, receiverSequence);

        // 5. 멱등키 COMPLETED + 201 응답 캐시 (lease_token 펜싱: 재점유당했으면 예외 → 전체 롤백)
        TransferResponse response = TransferResponse.of(transfer, command.receiverName());
        idempotencyService.complete(command.senderUserId(), endpoint, idempotencyKey, HttpStatus.CREATED.value(),
                serialize(response), leaseToken);

        return response;
    }

    private Wallet lockWallet(Long walletId) {
        return walletRepository.findByIdForUpdate(walletId)
                .orElseThrow(() -> new BusinessException(ErrorCode.INTERNAL_SERVER_ERROR));
    }

    private String serialize(TransferResponse response) {
        try {
            return objectMapper.writeValueAsString(response);
        } catch (JacksonException e) {
            throw new IllegalStateException(e);
        }
    }
}
