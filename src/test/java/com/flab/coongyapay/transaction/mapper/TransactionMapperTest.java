package com.flab.coongyapay.transaction.mapper;

import com.flab.coongyapay.transaction.enums.TransactionStatus;
import com.flab.coongyapay.transaction.enums.TransactionType;
import com.flab.coongyapay.transaction.mapper.dto.TransactionDto;
import com.flab.coongyapay.wallet.mapper.WalletMapper;
import com.flab.coongyapay.wallet.mapper.dto.WalletDto;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.boot.test.autoconfigure.MybatisTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;

@MybatisTest
class TransactionMapperTest {

    @Autowired
    private TransactionMapper transactionMapper;
    @Autowired
    private WalletMapper walletMapper;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void insert_성공하면_id_자동채번() {
        TransactionDto dto = getDto();
        transactionMapper.insert(dto);
        Assertions.assertThat(dto.getId()).isNotNull();
    }

    @Test
    void findById_아이디_없으면_Optional_empty() {
        TransactionDto dto = getDto();
        transactionMapper.insert(dto);
        Optional<TransactionDto> optional = transactionMapper.findById(dto.getId()+1);
        Assertions.assertThat(optional).isEmpty();
    }

    @Test
    void findById_아이디_있으면_row_반환() {
        TransactionDto dto = getDto();
        transactionMapper.insert(dto);
        Optional<TransactionDto> optional = transactionMapper.findById(dto.getId());
        Assertions.assertThat(optional).isPresent();
        Assertions.assertThat(optional.get().getWalletId()).isEqualTo(dto.getWalletId());
        Assertions.assertThat(optional.get().getTransactionType()).isEqualTo(dto.getTransactionType());
        Assertions.assertThat(optional.get().getAmount()).isEqualByComparingTo(dto.getAmount());
        Assertions.assertThat(optional.get().getStatus()).isEqualTo(dto.getStatus());
        Assertions.assertThat(optional.get().getRemark()).isEqualTo(dto.getRemark());
        Assertions.assertThat(optional.get().getCreatedAt()).isNotNull();
    }

    @Test
    void sumInFlightChargeByWalletId_처리중_충전_금액_반환() {
        TransactionDto createdDto = getDto();
        createdDto.setAmount(new BigDecimal(10_000));
        transactionMapper.insert(createdDto);

        TransactionDto withdrawingDto = getDto();
        withdrawingDto.setAmount(new BigDecimal(20_000));
        withdrawingDto.setStatus(TransactionStatus.WITHDRAWING.toString());
        transactionMapper.insert(withdrawingDto);

        TransactionDto withdrawnDto = getDto();
        withdrawnDto.setAmount(new BigDecimal(30_000));
        withdrawnDto.setStatus(TransactionStatus.WITHDRAWN.toString());
        transactionMapper.insert(withdrawnDto);

        TransactionDto depositingDto = getDto();
        depositingDto.setAmount(new BigDecimal(40_000));
        depositingDto.setStatus(TransactionStatus.DEPOSITING.toString());
        transactionMapper.insert(depositingDto);

        TransactionDto unknownDto = getDto();
        unknownDto.setAmount(new BigDecimal(50_000));
        unknownDto.setStatus(TransactionStatus.UNKNOWN.toString());
        transactionMapper.insert(unknownDto);

        TransactionDto compensatingDto = getDto();
        compensatingDto.setAmount(new BigDecimal(60_000));
        compensatingDto.setStatus(TransactionStatus.COMPENSATING.toString());
        transactionMapper.insert(compensatingDto);

        TransactionDto completedDto = getDto();
        completedDto.setAmount(new BigDecimal(70_000));
        completedDto.setStatus(TransactionStatus.COMPLETED.toString());
        transactionMapper.insert(completedDto);

        BigDecimal sumInFlightChargeByWalletId = transactionMapper.sumInFlightChargeByWalletId(1L);

        Assertions.assertThat(sumInFlightChargeByWalletId).isEqualByComparingTo(BigDecimal.valueOf(210_000));
    }

    @Test
    void sumInFlightChargeByWalletId_행_없으면_0_반환() {
        TransactionDto dto = getDto();
        transactionMapper.insert(dto);
        BigDecimal sumInFlightChargeByWalletId = transactionMapper.sumInFlightChargeByWalletId(dto.getWalletId()+1);

        Assertions.assertThat(sumInFlightChargeByWalletId).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void findChargeByIdAndUserId_사용자의_충전거래_반환() {
        WalletDto walletDto = new WalletDto(null, 1L, BigDecimal.ZERO, 0);
        walletMapper.insert(walletDto);

        TransactionDto dto = getDto();
        dto.setWalletId(walletDto.getId());
        transactionMapper.insert(dto);
        Optional<TransactionDto> chargeByIdAndUserId = transactionMapper.findChargeByIdAndUserId(dto.getId(), 1L);

        Assertions.assertThat(chargeByIdAndUserId).isPresent();
        Assertions.assertThat(chargeByIdAndUserId.get().getWalletId()).isEqualTo(dto.getWalletId());
        Assertions.assertThat(chargeByIdAndUserId.get().getTransactionType()).isEqualTo(dto.getTransactionType());
        Assertions.assertThat(chargeByIdAndUserId.get().getAmount()).isEqualByComparingTo(dto.getAmount());
        Assertions.assertThat(chargeByIdAndUserId.get().getStatus()).isEqualTo(dto.getStatus());
        Assertions.assertThat(chargeByIdAndUserId.get().getRemark()).isEqualTo(dto.getRemark());
        Assertions.assertThat(chargeByIdAndUserId.get().getCreatedAt()).isNotNull();
    }

    @Test
    void findChargeByIdAndUserId_다른_사용자의_충전거래_반환_안_함() {
        WalletDto walletDto = new WalletDto(null, 1L, BigDecimal.ZERO, 0);
        walletMapper.insert(walletDto);

        TransactionDto dto = getDto();
        dto.setWalletId(walletDto.getId());
        transactionMapper.insert(dto);
        Optional<TransactionDto> otherUserTransaction = transactionMapper.findChargeByIdAndUserId(dto.getId(), 2L);

        Assertions.assertThat(otherUserTransaction).isNotPresent();
    }

    @Test
    void findChargeByIdAndUserId_충전거래_아니면_반환_안_함() {
        WalletDto walletDto = new WalletDto(null, 1L, BigDecimal.ZERO, 0);
        walletMapper.insert(walletDto);

        TransactionDto dto = getDto();
        dto.setWalletId(walletDto.getId());
        dto.setTransactionType(TransactionType.WITHDRAW.toString());
        transactionMapper.insert(dto);
        Optional<TransactionDto> userWithdrawalTransaction = transactionMapper.findChargeByIdAndUserId(dto.getId(), 1L);

        Assertions.assertThat(userWithdrawalTransaction).isNotPresent();
    }

    @Test
    void isWithinFreshness는_30분_이내에는_true_반환() {
        TransactionDto dto = getDto();
        transactionMapper.insert(dto);
        Assertions.assertThat(transactionMapper.isWithinFreshness(dto.getId(), 30)).isTrue();
    }

    @Test
    void isWithinFreshness는_30분_초과시에는_false_반환() {
        TransactionDto dto = getDto();
        transactionMapper.insert(dto);
        jdbcTemplate.update("update transaction set first_attempt_at = DATE_SUB(NOW(), INTERVAL 31 MINUTE) where id = ?", dto.getId());
        Assertions.assertThat(transactionMapper.isWithinFreshness(dto.getId(), 30)).isFalse();
    }

    @Test
    void insertCompletedTransfer_완료시각은_DB가_기록하고_재시도시각은_NULL() {
        TransactionDto dto = transferDto(1L, BigDecimal.valueOf(50_000));
        transactionMapper.insertCompletedTransfer(dto);

        TransactionDto saved = transactionMapper.findById(dto.getId()).orElseThrow();
        Assertions.assertThat(saved.getTransactionType()).isEqualTo(TransactionType.TRANSFER.name());
        Assertions.assertThat(saved.getStatus()).isEqualTo(TransactionStatus.COMPLETED.name());
        Assertions.assertThat(saved.getCompletedAt()).isNotNull();
        Assertions.assertThat(jdbcTemplate.queryForObject(
                "select next_retry_at from transaction where id = ?", LocalDateTime.class, dto.getId())).isNull();
    }

    @Test
    void sumTodayTransferAmountByWalletId_오늘_완료된_송금만_합산() {
        Long walletId = uniqueWalletId();
        transactionMapper.insertCompletedTransfer(transferDto(walletId, BigDecimal.valueOf(10_000)));
        transactionMapper.insertCompletedTransfer(transferDto(walletId, BigDecimal.valueOf(20_000)));

        // 어제 23:59:59 송금은 제외 (하루 경계는 DB 세션 타임존 기준 CURDATE())
        TransactionDto yesterday = transferDto(walletId, BigDecimal.valueOf(400_000));
        transactionMapper.insertCompletedTransfer(yesterday);
        jdbcTemplate.update("update transaction set created_at = DATE_SUB(CURDATE(), INTERVAL 1 SECOND) where id = ?", yesterday.getId());

        // 같은 지갑의 충전은 제외
        TransactionDto charge = getDto();
        charge.setWalletId(walletId);
        charge.setAmount(BigDecimal.valueOf(800_000));
        transactionMapper.insert(charge);

        Assertions.assertThat(transactionMapper.sumTodayTransferAmountByWalletId(walletId))
                .isEqualByComparingTo(BigDecimal.valueOf(30_000));
    }

    @Test
    void sumTodayTransferAmountByWalletId_송금_없으면_0() {
        Assertions.assertThat(transactionMapper.sumTodayTransferAmountByWalletId(uniqueWalletId()))
                .isEqualByComparingTo(BigDecimal.ZERO);
    }

    private static TransactionDto transferDto(Long walletId, BigDecimal amount) {
        return new TransactionDto(null, walletId, null, TransactionType.TRANSFER.name(), null, amount, TransactionStatus.COMPLETED.name(), "쿵야", null, null, null);
    }

    private static Long uniqueWalletId() {
        return System.nanoTime() % 1_000_000_000L;
    }

    private static TransactionDto getDto() {
        return new TransactionDto(null, 1L, 1L, TransactionType.CHARGE.toString(), null, BigDecimal.ONE, TransactionStatus.CREATED.toString(), "김쿵야", null, null, null);
    }
}