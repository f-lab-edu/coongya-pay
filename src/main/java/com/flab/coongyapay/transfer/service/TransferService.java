package com.flab.coongyapay.transfer.service;

import com.flab.coongyapay.common.exception.BusinessException;
import com.flab.coongyapay.common.exception.ErrorCode;
import com.flab.coongyapay.common.util.NameMasker;
import com.flab.coongyapay.common.util.RequestHashUtil;
import com.flab.coongyapay.fds.FdsClient;
import com.flab.coongyapay.fds.FdsContext;
import com.flab.coongyapay.fds.FdsResult;
import com.flab.coongyapay.idempotency.service.ClaimResult;
import com.flab.coongyapay.idempotency.service.IdempotencyService;
import com.flab.coongyapay.transaction.domain.Transaction;
import com.flab.coongyapay.transaction.repository.TransactionRepository;
import com.flab.coongyapay.transfer.controller.dto.ReceiverLookupResponse;
import com.flab.coongyapay.transfer.controller.dto.TransferDetailResponse;
import com.flab.coongyapay.transfer.controller.dto.TransferRequest;
import com.flab.coongyapay.transfer.controller.dto.TransferResponse;
import com.flab.coongyapay.transfer.repository.TransferRepository;
import com.flab.coongyapay.user.domain.User;
import com.flab.coongyapay.user.repository.UserRepository;
import com.flab.coongyapay.user.service.UserTransferPinVerifier;
import com.flab.coongyapay.wallet.domain.Wallet;
import com.flab.coongyapay.wallet.repository.WalletRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionTimedOutException;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.Locale;

@Slf4j
@Service
@RequiredArgsConstructor
public class TransferService {
    private static final String DELIMITER = "|";
    private static final String ENDPOINT = "POST /api/v1/transfers";

    private final IdempotencyService idempotencyService;
    private final UserRepository userRepository;
    private final WalletRepository walletRepository;
    private final TransactionRepository transactionRepository;
    private final TransferRepository transferRepository;
    private final UserTransferPinVerifier userTransferPinVerifier;
    private final FdsClient fdsClient;
    private final TransferTransaction transferTransaction;
    private final ObjectMapper objectMapper;

    public TransferResult transfer(User sender, String idempotencyKey, TransferRequest request) {
        // 1. 멱등키 형식 검증
        idempotencyService.validateIdempotencyKey(idempotencyKey);

        // 2. 멱등키 선점
        String receiverEmail = normalizeEmail(request.getReceiverEmail());
        String requestHash = RequestHashUtil.sha256Hex(canonicalize(receiverEmail, request));
        ClaimResult claimed = idempotencyService.claim(sender.getId(), ENDPOINT, idempotencyKey, requestHash);
        if (claimed.isReplayed()) {
            String cachedBody = claimed.getCachedResponseBody();
            return TransferResult.replay(extractTransferId(cachedBody), claimed.getResponseHttpStatus(), cachedBody);
        }

        try {
            return TransferResult.fresh(execute(sender, idempotencyKey, receiverEmail, request, claimed.getLeaseToken()));
        } catch (RuntimeException e) {
            // T1 이전 거부든 T1 롤백이든 부수 효과가 없으므로 키를 반환해 같은 키로 재시도할 수 있게 한다.
            // 커밋됐는데 응답만 유실된 경우엔 키가 이미 COMPLETED라 반환(PROCESSING + lease_token 조건 DELETE)이 no-op이다.
            releaseQuietly(sender.getId(), idempotencyKey, claimed.getLeaseToken(), e);
            throw translate(e);
        }
    }

    public ReceiverLookupResponse lookupReceiver(Long senderUserId, String email) {
        Receiver receiver = resolveReceiver(senderUserId, normalizeEmail(email));
        return new ReceiverLookupResponse(NameMasker.mask(receiver.user().getName()));
    }

    @Transactional(readOnly = true)
    public TransferDetailResponse getTransfer(Long userId, Long transferId) {
        return transferRepository.findDetailByIdAndUserId(transferId, userId)
                .map(detail -> TransferDetailResponse.of(detail, userId))
                .orElseThrow(() -> new BusinessException(ErrorCode.TRANSACTION_NOT_FOUND));
    }

    private TransferResponse execute(User sender, String idempotencyKey, String receiverEmail, TransferRequest request, Long leaseToken) {
        BigDecimal amount = request.getAmount();

        // 3. 수취인 조회
        Receiver receiver = resolveReceiver(sender.getId(), receiverEmail);
        Wallet senderWallet = walletRepository.findByUserId(sender.getId())
                .orElseThrow(() -> new BusinessException(ErrorCode.INTERNAL_SERVER_ERROR));

        // 4. 사전 검증(비잠금, best-effort): 본인 정보인 잔액·일일 한도만.
        //    수취인 보유 한도는 PIN 없이 상대 잔액을 추정하는 오라클이 되므로 PIN 통과 후 T1에서만 검사한다.
        TransferValidator.validateBalance(senderWallet, amount);
        TransferValidator.validateDailyLimit(transactionRepository.sumTodayTransferAmountByWalletId(senderWallet.getId()), amount);

        // 5. 송금비밀번호 검증
        userTransferPinVerifier.verify(sender.getId(), request.getTransferPin());

        // 6. FDS 평가 (트랜잭션/락 밖)
        evaluateFds(sender.getId(), receiver.user().getId(), amount);

        // 7. T1 송금 커밋
        String remark = Transaction.resolveRemark(request.getRemark(), sender.getName());
        TransferCommand command = new TransferCommand(sender.getId(), senderWallet.getId(), receiver.wallet().getId(),
                receiver.user().getName(), amount, remark);
        return transferTransaction.commit(command, ENDPOINT, idempotencyKey, leaseToken);
    }

    private Receiver resolveReceiver(Long senderUserId, String receiverEmail) {
        User receiverUser = userRepository.findByEmail(receiverEmail)
                .orElseThrow(() -> new BusinessException(ErrorCode.RECEIVER_NOT_FOUND));
        if (receiverUser.getId().equals(senderUserId)) {
            throw new BusinessException(ErrorCode.SAME_ACCOUNT_TRANSFER);
        }

        Wallet receiverWallet = walletRepository.findByUserId(receiverUser.getId())
                .orElseThrow(() -> new BusinessException(ErrorCode.RECEIVER_NOT_FOUND));
        return new Receiver(receiverUser, receiverWallet);
    }

    // FDS 장애 시 fail-open: 탐지 시스템 장애로 전체 송금을 막지 않고 REVIEW로 간주해 사후 검토 대상으로 남긴다.
    private void evaluateFds(Long senderUserId, Long receiverUserId, BigDecimal amount) {
        FdsResult result;
        try {
            result = fdsClient.evaluate(new FdsContext(senderUserId, receiverUserId, amount));
        } catch (RuntimeException e) {
            log.warn("FDS unavailable, fail-open as REVIEW: senderUserId={}, receiverUserId={}", senderUserId, receiverUserId, e);
            return;
        }

        if (result.isBlocked()) {
            throw new BusinessException(ErrorCode.FDS_BLOCKED);
        }
        if (result.needsReview()) {
            log.warn("FDS REVIEW: senderUserId={}, receiverUserId={}", senderUserId, receiverUserId);
        }
    }

    private RuntimeException translate(RuntimeException e) {
        if (e instanceof TransientDataAccessException || e instanceof TransactionTimedOutException) {
            log.warn("Transfer failed by lock contention or timeout", e);
            return new BusinessException(ErrorCode.TRANSFER_TEMPORARILY_UNAVAILABLE);
        }
        return e;
    }

    private void releaseQuietly(Long userId, String idempotencyKey, Long leaseToken, RuntimeException cause) {
        try {
            idempotencyService.release(userId, ENDPOINT, idempotencyKey, leaseToken);
        } catch (RuntimeException releaseFailure) {
            cause.addSuppressed(releaseFailure);
            log.error("Failed to release idempotency key; it will be reclaimable after lease expiry", releaseFailure);
        }
    }

    private Long extractTransferId(String cachedBody) {
        return objectMapper.readTree(cachedBody).path("transferId").asLong();
    }

    // user.email collation이 대소문자를 구분하지 않으므로 같은 수취인의 정직한 재시도가 422가 되지 않게 정규화한다.
    private String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private String canonicalize(String receiverEmail, TransferRequest request) {
        return receiverEmail + DELIMITER
                + request.getAmount().stripTrailingZeros().toPlainString() + DELIMITER
                + (request.getRemark() == null ? "" : request.getRemark());
    }

    private record Receiver(User user, Wallet wallet) {
    }
}
