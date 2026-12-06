package com.flab.coongyapay.transfer.controller;

import com.flab.coongyapay.common.util.RequestHashUtil;
import com.flab.coongyapay.fds.FdsClient;
import com.flab.coongyapay.fds.FdsResult;
import com.flab.coongyapay.idempotency.service.IdempotencyService;
import com.flab.coongyapay.reconciliation.mapper.ReconciliationMapper;
import com.flab.coongyapay.transaction.domain.Transaction;
import com.flab.coongyapay.transaction.domain.TransactionEntry;
import com.flab.coongyapay.transaction.enums.TransactionEntryType;
import com.flab.coongyapay.transaction.repository.TransactionEntryRepository;
import com.flab.coongyapay.transaction.repository.TransactionRepository;
import com.flab.coongyapay.transfer.TransferTestFixture;
import com.flab.coongyapay.transfer.controller.dto.ReceiverLookupRequest;
import com.flab.coongyapay.transfer.controller.dto.TransferRequest;
import com.flab.coongyapay.user.domain.User;
import com.flab.coongyapay.wallet.domain.Wallet;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.mybatis.spring.SqlSessionTemplate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TransferTestFixture.class)
// @Transactional: 커밋된 데이터가 공유 Testcontainer를 오염시키지 않도록 테스트 후 롤백
@Transactional
class TransferControllerIntegrationTest {

    private static final String TRANSFERS = "/api/v1/transfers";
    private static final String LOOKUP = "/api/v1/transfers/receivers/lookup";

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private TransferTestFixture fixture;
    @Autowired private TransactionRepository transactionRepository;
    @Autowired private TransactionEntryRepository transactionEntryRepository;
    @Autowired private IdempotencyService idempotencyService;
    @Autowired private ReconciliationMapper reconciliationMapper;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private SqlSessionTemplate sqlSessionTemplate;

    @MockitoBean private FdsClient fdsClient;

    private User sender;
    private User receiver;

    @BeforeEach
    void setUp() {
        when(fdsClient.evaluate(any())).thenReturn(FdsResult.pass());
        sender = fixture.signupWithBalance("김쿵야", 100_000);
        receiver = fixture.signup("샐리박");
    }

    // ===== 송금 요청 =====

    @Test
    void 송금하면_201과_Location을_반환하고_양쪽_잔액과_원장이_반영된다() throws Exception {
        MvcResult result = transfer(sender, newKey(), request(receiver.getEmail(), 50_000, "쿵야점심", TransferTestFixture.PIN))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.amount").value(50_000))
                .andExpect(jsonPath("$.remark").value("쿵야점심"))
                .andExpect(jsonPath("$.receiverName").value("샐*박"))
                .andExpect(jsonPath("$.completedAt").isNotEmpty())
                .andReturn();

        Long transferId = transferId(result);
        Assertions.assertThat(result.getResponse().getHeader("Location")).isEqualTo(TRANSFERS + "/" + transferId);

        Wallet senderWallet = fixture.wallet(sender);
        Wallet receiverWallet = fixture.wallet(receiver);
        Assertions.assertThat(senderWallet.getBalance()).isEqualByComparingTo(BigDecimal.valueOf(50_000));
        Assertions.assertThat(senderWallet.getVersion()).isEqualTo(2);
        Assertions.assertThat(receiverWallet.getBalance()).isEqualByComparingTo(BigDecimal.valueOf(50_000));
        Assertions.assertThat(receiverWallet.getVersion()).isEqualTo(1);

        TransactionEntry debit = transactionEntryRepository.findByTransactionIdAndEntryType(transferId, TransactionEntryType.DEBIT).orElseThrow();
        Assertions.assertThat(debit.getWalletId()).isEqualTo(senderWallet.getId());
        Assertions.assertThat(debit.getBalanceAfter()).isEqualByComparingTo(BigDecimal.valueOf(50_000));
        Assertions.assertThat(debit.getWalletSequence()).isEqualTo(2);
        TransactionEntry credit = transactionEntryRepository.findByTransactionIdAndEntryType(transferId, TransactionEntryType.CREDIT).orElseThrow();
        Assertions.assertThat(credit.getWalletId()).isEqualTo(receiverWallet.getId());
        Assertions.assertThat(credit.getBalanceAfter()).isEqualByComparingTo(BigDecimal.valueOf(50_000));
        Assertions.assertThat(credit.getWalletSequence()).isEqualTo(1);
    }

    @Test
    void 전액을_송금하면_지급인_잔액이_0이_된다() throws Exception {
        transfer(sender, newKey(), request(receiver.getEmail(), 100_000, null, TransferTestFixture.PIN))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.remark").value("김쿵야"));

        Assertions.assertThat(fixture.wallet(sender).getBalance()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void 송금_후_내부_대사_불변식_위반이_생기지_않는다() throws Exception {
        int balanceBefore = reconciliationMapper.countBalanceMismatches(null);
        int versionBefore = reconciliationMapper.countVersionIntegrityViolations(null);
        int transferBefore = reconciliationMapper.countCompletedTransfersWithoutBalancedEntries(null);

        transfer(sender, newKey(), request(receiver.getEmail(), 30_000, null, TransferTestFixture.PIN))
                .andExpect(status().isCreated());

        Assertions.assertThat(reconciliationMapper.countBalanceMismatches(null)).isEqualTo(balanceBefore);
        Assertions.assertThat(reconciliationMapper.countVersionIntegrityViolations(null)).isEqualTo(versionBefore);
        Assertions.assertThat(reconciliationMapper.countCompletedTransfersWithoutBalancedEntries(null)).isEqualTo(transferBefore);
    }

    @Test
    void 미인증이면_401_UNAUTHORIZED() throws Exception {
        mockMvc.perform(post(TRANSFERS)
                        .header("Idempotency-Key", newKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(request(receiver.getEmail(), 10_000, null, TransferTestFixture.PIN))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "not-a-uuid"})
    void 멱등키가_없거나_UUID가_아니면_400_INVALID_IDEMPOTENCY_KEY(String key) throws Exception {
        transfer(sender, key, request(receiver.getEmail(), 10_000, null, TransferTestFixture.PIN))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_IDEMPOTENCY_KEY"));
    }

    @Test
    void 필수값이_없으면_400_FIELD_REQUIRED() throws Exception {
        transfer(sender, newKey(), request(receiver.getEmail(), null, null, TransferTestFixture.PIN))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("FIELD_REQUIRED"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "2000001", "100.5"})
    void 금액이_범위를_벗어나거나_소수점이면_400_INVALID_TRANSFER_AMOUNT(String amount) throws Exception {
        TransferRequest request = new TransferRequest(receiver.getEmail(), new BigDecimal(amount), null, TransferTestFixture.PIN);

        transfer(sender, newKey(), request)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_TRANSFER_AMOUNT"));
    }

    @Test
    void 적요가_8자면_400_INVALID_REMARK_LENGTH() throws Exception {
        transfer(sender, newKey(), request(receiver.getEmail(), 10_000, "가나다라마바사아", TransferTestFixture.PIN))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REMARK_LENGTH"));
    }

    @Test
    void 본인_이메일로_송금하면_대소문자가_달라도_400_SAME_ACCOUNT_TRANSFER() throws Exception {
        transfer(sender, newKey(), request(sender.getEmail().toUpperCase(), 10_000, null, TransferTestFixture.PIN))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SAME_ACCOUNT_TRANSFER"));
    }

    @Test
    void 없는_이메일이면_404_RECEIVER_NOT_FOUND() throws Exception {
        transfer(sender, newKey(), request("nobody-" + UUID.randomUUID() + "@coongya.com", 10_000, null, TransferTestFixture.PIN))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RECEIVER_NOT_FOUND"));
    }

    @Test
    void 탈퇴한_회원이면_404_RECEIVER_NOT_FOUND() throws Exception {
        softDelete(receiver);

        transfer(sender, newKey(), request(receiver.getEmail(), 10_000, null, TransferTestFixture.PIN))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RECEIVER_NOT_FOUND"));
    }

    @Test
    void 잔액이_부족하면_잔액을_알려주고_PIN_검증까지_가지_않는다() throws Exception {
        User poor = fixture.signupWithBalance("가난뱅이", 10_000);

        transfer(poor, newKey(), request(receiver.getEmail(), 20_000, null, TransferTestFixture.WRONG_PIN))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_BALANCE"))
                .andExpect(jsonPath("$.message").value("출금할 수 있는 돈이 10,000원이에요."));

        Assertions.assertThat(failedPinCount(poor)).isZero();
    }

    @Test
    void 오늘_이체액과_합쳐_1천만원을_넘으면_400_DAILY_TRANSFER_LIMIT_EXCEEDED() throws Exception {
        User rich = fixture.signupWithBalance("부자", 2_000_000);
        recordTodayTransfer(rich, 9_900_000);

        transfer(rich, newKey(), request(receiver.getEmail(), 200_000, null, TransferTestFixture.PIN))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("DAILY_TRANSFER_LIMIT_EXCEEDED"));

        Assertions.assertThat(fixture.wallet(rich).getBalance()).isEqualByComparingTo(BigDecimal.valueOf(2_000_000));
    }

    @Test
    void 오늘_이체액과_합쳐_정확히_1천만원까지는_허용한다() throws Exception {
        User rich = fixture.signupWithBalance("부자", 2_000_000);
        recordTodayTransfer(rich, 8_000_000);

        transfer(rich, newKey(), request(receiver.getEmail(), 2_000_000, null, TransferTestFixture.PIN))
                .andExpect(status().isCreated());
    }

    @Test
    void 수취인_보유한도를_넘으면_잔액을_노출하지_않고_400_RECEIVER_WALLET_BALANCE_LIMIT_EXCEEDED() throws Exception {
        fixture.fund(receiver, 1_950_000);

        transfer(sender, newKey(), request(receiver.getEmail(), 50_001, null, TransferTestFixture.PIN))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("RECEIVER_WALLET_BALANCE_LIMIT_EXCEEDED"))
                .andExpect(jsonPath("$.message").value("수취인이 받을 수 있는 페이머니 한도를 초과하여 송금할 수 없습니다."));
        transfer(sender, newKey(), request(receiver.getEmail(), 50_000, null, TransferTestFixture.PIN))
                .andExpect(status().isCreated());
    }

    @Test
    void 수취인의_진행중_충전까지_합쳐_보유한도를_넘으면_400() throws Exception {
        User rich = fixture.signupWithBalance("부자", 1_000_000);
        fixture.fund(receiver, 1_000_000);
        Wallet receiverWallet = fixture.wallet(receiver);
        transactionRepository.save(Transaction.createCharge(receiverWallet.getId(), null, BigDecimal.valueOf(900_000), "충전"));

        transfer(rich, newKey(), request(receiver.getEmail(), 200_000, null, TransferTestFixture.PIN))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("RECEIVER_WALLET_BALANCE_LIMIT_EXCEEDED"));
    }

    @Test
    void 틀린_PIN이면_수취인_한도_초과_여부를_드러내지_않고_401() throws Exception {
        fixture.fund(receiver, 2_000_000);

        transfer(sender, newKey(), request(receiver.getEmail(), 10_000, null, TransferTestFixture.WRONG_PIN))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_TRANSFER_PIN"));
    }

    @Test
    void PIN이_틀리면_401과_누적_실패횟수를_알려준다() throws Exception {
        transfer(sender, newKey(), request(receiver.getEmail(), 10_000, null, TransferTestFixture.WRONG_PIN))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_TRANSFER_PIN"))
                .andExpect(jsonPath("$.message").value("송금 비밀번호를 확인해주세요. (1/5회 오류)"));
        transfer(sender, newKey(), request(receiver.getEmail(), 10_000, null, TransferTestFixture.WRONG_PIN))
                .andExpect(jsonPath("$.message").value("송금 비밀번호를 확인해주세요. (2/5회 오류)"));

        Assertions.assertThat(fixture.wallet(sender).getBalance()).isEqualByComparingTo(BigDecimal.valueOf(100_000));
    }

    @Test
    void PIN이_잠겨있으면_423_TRANSFER_PIN_LOCKED() throws Exception {
        jdbcTemplate.update("update user_transfer_pin set failed_transfer_pin_count = 5, locked_until = '9999-12-31 23:59:59' where user_id = ?",
                sender.getId());

        transfer(sender, newKey(), request(receiver.getEmail(), 10_000, null, TransferTestFixture.PIN))
                .andExpect(status().isLocked())
                .andExpect(jsonPath("$.code").value("TRANSFER_PIN_LOCKED"));
    }

    @Test
    void FDS가_차단하면_400_FDS_BLOCKED이고_거래가_생기지_않으며_키를_다시_쓸_수_있다() throws Exception {
        when(fdsClient.evaluate(any())).thenReturn(FdsResult.block());
        String key = newKey();
        TransferRequest request = request(receiver.getEmail(), 10_000, null, TransferTestFixture.PIN);

        transfer(sender, key, request)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("FDS_BLOCKED"));
        Assertions.assertThat(transactionRepository.sumTodayTransferAmountByWalletId(fixture.wallet(sender).getId()))
                .isEqualByComparingTo(BigDecimal.ZERO);

        when(fdsClient.evaluate(any())).thenReturn(FdsResult.pass());
        transfer(sender, key, request).andExpect(status().isCreated());
    }

    @Test
    void FDS_호출이_실패하면_fail_open으로_송금한다() throws Exception {
        when(fdsClient.evaluate(any())).thenThrow(new IllegalStateException("FDS down"));

        transfer(sender, newKey(), request(receiver.getEmail(), 10_000, null, TransferTestFixture.PIN))
                .andExpect(status().isCreated());
    }

    @Test
    void 같은_키로_다시_요청하면_같은_201을_재생하고_한번만_송금된다() throws Exception {
        String key = newKey();
        TransferRequest request = request(receiver.getEmail(), 10_000, null, TransferTestFixture.PIN);

        Long firstId = transferId(transfer(sender, key, request).andExpect(status().isCreated()).andReturn());
        MvcResult replay = transfer(sender, key, request)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.transferId").value(firstId))
                .andReturn();

        Assertions.assertThat(replay.getResponse().getHeader("Location")).isEqualTo(TRANSFERS + "/" + firstId);
        Assertions.assertThat(fixture.wallet(sender).getBalance()).isEqualByComparingTo(BigDecimal.valueOf(90_000));
        Assertions.assertThat(fixture.wallet(receiver).getBalance()).isEqualByComparingTo(BigDecimal.valueOf(10_000));
    }

    @Test
    void 같은_키가_처리중이면_409_IDEMPOTENCY_KEY_PROCESSING() throws Exception {
        String key = newKey();
        String hash = RequestHashUtil.sha256Hex(receiver.getEmail().toLowerCase() + "|10000|");
        idempotencyService.claim(sender.getId(), "POST /api/v1/transfers", key, hash);

        transfer(sender, key, request(receiver.getEmail(), 10_000, null, TransferTestFixture.PIN))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_PROCESSING"));
    }

    @Test
    void 같은_키로_다른_본문을_보내면_422_IDEMPOTENCY_KEY_CONFLICT() throws Exception {
        String key = newKey();
        transfer(sender, key, request(receiver.getEmail(), 10_000, null, TransferTestFixture.PIN))
                .andExpect(status().isCreated());

        transfer(sender, key, request(receiver.getEmail(), 20_000, null, TransferTestFixture.PIN))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_CONFLICT"));
    }

    @Test
    void 실패한_요청의_키는_소모되지_않아_충전_후_같은_키로_재시도할_수_있다() throws Exception {
        String key = newKey();
        TransferRequest request = request(receiver.getEmail(), 150_000, null, TransferTestFixture.PIN);

        transfer(sender, key, request)
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_BALANCE"));
        fixture.fund(sender, 50_000);
        transfer(sender, key, request)
                .andExpect(status().isCreated());
    }

    // ===== 송금 상세 조회 =====

    @Test
    void 지급인이_조회하면_SENT와_수취인_마스킹_이름() throws Exception {
        Long transferId = completedTransfer();

        mockMvc.perform(get(TRANSFERS + "/" + transferId).with(user(fixture.principal(sender))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transferId").value(transferId))
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.direction").value("SENT"))
                .andExpect(jsonPath("$.counterpartyName").value("샐*박"))
                .andExpect(jsonPath("$.amount").value(10_000));
    }

    @Test
    void 수취인이_조회하면_RECEIVED와_지급인_마스킹_이름() throws Exception {
        Long transferId = completedTransfer();

        mockMvc.perform(get(TRANSFERS + "/" + transferId).with(user(fixture.principal(receiver))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.direction").value("RECEIVED"))
                .andExpect(jsonPath("$.counterpartyName").value("김*야"));
    }

    @Test
    void 미인증_상세조회는_401() throws Exception {
        mockMvc.perform(get(TRANSFERS + "/1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void 제3자나_없는_거래를_조회하면_404_TRANSACTION_NOT_FOUND() throws Exception {
        Long transferId = completedTransfer();
        User stranger = fixture.signup("이남남");

        mockMvc.perform(get(TRANSFERS + "/" + transferId).with(user(fixture.principal(stranger))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TRANSACTION_NOT_FOUND"));
        mockMvc.perform(get(TRANSFERS + "/" + (transferId + 1_000_000)).with(user(fixture.principal(sender))))
                .andExpect(status().isNotFound());
    }

    @Test
    void 본인의_충전_거래_id로_조회하면_404() throws Exception {
        Transaction charge = transactionRepository.save(
                Transaction.createCharge(fixture.wallet(sender).getId(), null, BigDecimal.ONE, "충전"));

        mockMvc.perform(get(TRANSFERS + "/" + charge.getId()).with(user(fixture.principal(sender))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TRANSACTION_NOT_FOUND"));
    }

    // ===== 수취인 확인 =====

    @Test
    void 수취인_확인은_마스킹된_이름만_돌려준다() throws Exception {
        lookup(sender, receiver.getEmail())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.receiverName").value("샐*박"))
                .andExpect(jsonPath("$.userId").doesNotExist());
    }

    @Test
    void 본인_이메일을_확인하면_400_SAME_ACCOUNT_TRANSFER() throws Exception {
        lookup(sender, sender.getEmail())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SAME_ACCOUNT_TRANSFER"));
    }

    @Test
    void 없거나_탈퇴한_이메일을_확인하면_404_RECEIVER_NOT_FOUND() throws Exception {
        lookup(sender, "nobody-" + UUID.randomUUID() + "@coongya.com")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RECEIVER_NOT_FOUND"));

        softDelete(receiver);
        lookup(sender, receiver.getEmail())
                .andExpect(status().isNotFound());
    }

    @Test
    void 이메일_형식이_아니면_400_INVALID_EMAIL_FORMAT() throws Exception {
        lookup(sender, "not-an-email")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_EMAIL_FORMAT"));
    }

    @Test
    void 미인증_수취인_확인은_401() throws Exception {
        mockMvc.perform(post(LOOKUP)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new ReceiverLookupRequest(receiver.getEmail()))))
                .andExpect(status().isUnauthorized());
    }

    private ResultActions transfer(User user, String key, TransferRequest request) throws Exception {
        return mockMvc.perform(post(TRANSFERS)
                .with(user(fixture.principal(user)))
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(request)));
    }

    private ResultActions lookup(User user, String email) throws Exception {
        return mockMvc.perform(post(LOOKUP)
                .with(user(fixture.principal(user)))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(new ReceiverLookupRequest(email))));
    }

    private Long completedTransfer() throws Exception {
        return transferId(transfer(sender, newKey(), request(receiver.getEmail(), 10_000, null, TransferTestFixture.PIN))
                .andExpect(status().isCreated())
                .andReturn());
    }

    private void recordTodayTransfer(User user, long amount) {
        transactionRepository.saveCompletedTransfer(
                Transaction.createTransfer(fixture.wallet(user).getId(), BigDecimal.valueOf(Math.min(amount, 2_000_000)), "이전송금"));
        if (amount > 2_000_000) {
            recordTodayTransfer(user, amount - 2_000_000);
        }
    }

    // JdbcTemplate 갱신은 MyBatis 1차 캐시를 비우지 않는다. 테스트 전체가 한 트랜잭션(한 SqlSession)이라 직접 비운다.
    private void softDelete(User user) {
        jdbcTemplate.update("update user set deleted_at = NOW() where id = ?", user.getId());
        sqlSessionTemplate.clearCache();
    }

    private int failedPinCount(User user) {
        return jdbcTemplate.queryForObject("select failed_transfer_pin_count from user_transfer_pin where user_id = ?",
                Integer.class, user.getId());
    }

    private Long transferId(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString()).path("transferId").asLong();
    }

    private TransferRequest request(String email, Integer amount, String remark, String pin) {
        return new TransferRequest(email, amount == null ? null : BigDecimal.valueOf(amount), remark, pin);
    }

    private String json(Object body) {
        return objectMapper.writeValueAsString(body);
    }

    private static String newKey() {
        return UUID.randomUUID().toString();
    }
}
