package com.flab.coongyapay.transfer.service;

import com.flab.coongyapay.common.exception.BusinessException;
import com.flab.coongyapay.common.exception.ErrorCode;
import com.flab.coongyapay.fds.FdsClient;
import com.flab.coongyapay.fds.FdsResult;
import com.flab.coongyapay.idempotency.service.ClaimResult;
import com.flab.coongyapay.idempotency.service.IdempotencyService;
import com.flab.coongyapay.transaction.repository.TransactionRepository;
import com.flab.coongyapay.transfer.controller.dto.TransferRequest;
import com.flab.coongyapay.transfer.controller.dto.TransferResponse;
import com.flab.coongyapay.transfer.repository.TransferRepository;
import com.flab.coongyapay.user.domain.User;
import com.flab.coongyapay.user.repository.UserRepository;
import com.flab.coongyapay.user.service.UserTransferPinVerifier;
import com.flab.coongyapay.wallet.domain.Wallet;
import com.flab.coongyapay.wallet.repository.WalletRepository;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.transaction.TransactionTimedOutException;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class TransferServiceTest {

    private static final String ENDPOINT = "POST /api/v1/transfers";
    private static final long LEASE_TOKEN = 7L;

    @InjectMocks private TransferService transferService;

    @Mock private IdempotencyService idempotencyService;
    @Mock private UserRepository userRepository;
    @Mock private WalletRepository walletRepository;
    @Mock private TransactionRepository transactionRepository;
    @Mock private TransferRepository transferRepository;
    @Mock private UserTransferPinVerifier userTransferPinVerifier;
    @Mock private FdsClient fdsClient;
    @Mock private TransferTransaction transferTransaction;
    @Mock private ObjectMapper objectMapper;

    private final User sender = User.from(1L, "sender@coongya.com", "김쿵야");
    private final User receiver = User.from(2L, "receiver@coongya.com", "샐리박");
    private final String key = UUID.randomUUID().toString();
    private final TransferRequest request = new TransferRequest("receiver@coongya.com", BigDecimal.valueOf(10_000), null, "123456");

    @BeforeEach
    void setUp() {
        when(idempotencyService.claim(eq(1L), eq(ENDPOINT), eq(key), anyString())).thenReturn(ClaimResult.newRequest(LEASE_TOKEN));
        when(userRepository.findByEmail("receiver@coongya.com")).thenReturn(Optional.of(receiver));
        when(walletRepository.findByUserId(1L)).thenReturn(Optional.of(Wallet.from(10L, 1L, BigDecimal.valueOf(100_000), 1)));
        when(walletRepository.findByUserId(2L)).thenReturn(Optional.of(Wallet.from(20L, 2L, BigDecimal.ZERO, 0)));
        when(transactionRepository.sumTodayTransferAmountByWalletId(10L)).thenReturn(BigDecimal.ZERO);
        when(fdsClient.evaluate(any())).thenReturn(FdsResult.pass());
        when(transferTransaction.commit(any(), eq(ENDPOINT), eq(key), eq(LEASE_TOKEN)))
                .thenReturn(new TransferResponse(99L, "COMPLETED", BigDecimal.valueOf(10_000), "김쿵야", "샐*박", null));
    }

    static Stream<RuntimeException> 락_경합_예외() {
        return Stream.of(
                new CannotAcquireLockException("lock wait timeout"),
                new QueryTimeoutException("query timeout"),
                new TransactionTimedOutException("transaction timeout"));
    }

    @ParameterizedTest
    @MethodSource("락_경합_예외")
    void T1이_락_대기초과나_타임아웃으로_실패하면_503으로_바꾸고_키를_반환한다(RuntimeException lockFailure) {
        when(transferTransaction.commit(any(), eq(ENDPOINT), eq(key), eq(LEASE_TOKEN))).thenThrow(lockFailure);

        Assertions.assertThatThrownBy(() -> transferService.transfer(sender, key, request))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.TRANSFER_TEMPORARILY_UNAVAILABLE);

        verify(idempotencyService).release(1L, ENDPOINT, key, LEASE_TOKEN);
    }

    @Test
    void T1이_일시적이지_않은_오류로_실패하면_그대로_던지고_키를_반환한다() {
        DataIntegrityViolationException failure = new DataIntegrityViolationException("duplicate entry");
        when(transferTransaction.commit(any(), eq(ENDPOINT), eq(key), eq(LEASE_TOKEN))).thenThrow(failure);

        Assertions.assertThatThrownBy(() -> transferService.transfer(sender, key, request)).isSameAs(failure);

        verify(idempotencyService).release(1L, ENDPOINT, key, LEASE_TOKEN);
    }

    @Test
    void 키_반환이_실패해도_원래_예외를_가리지_않는다() {
        when(userRepository.findByEmail("receiver@coongya.com")).thenReturn(Optional.empty());
        doThrow(new IllegalStateException("db down")).when(idempotencyService).release(1L, ENDPOINT, key, LEASE_TOKEN);

        Assertions.assertThatThrownBy(() -> transferService.transfer(sender, key, request))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.RECEIVER_NOT_FOUND);
    }

    @Test
    void FDS가_REVIEW면_송금을_진행한다() {
        when(fdsClient.evaluate(any())).thenReturn(FdsResult.review());

        transferService.transfer(sender, key, request);

        verify(transferTransaction).commit(any(), eq(ENDPOINT), eq(key), eq(LEASE_TOKEN));
    }

    @Test
    void 수취인_보유한도는_사전검증하지_않고_T1에서만_검사한다() {
        transferService.transfer(sender, key, request);

        verify(transactionRepository, never()).sumInFlightChargeByWalletId(any());
    }
}
