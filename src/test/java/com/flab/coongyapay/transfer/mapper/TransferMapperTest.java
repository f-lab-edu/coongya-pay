package com.flab.coongyapay.transfer.mapper;

import com.flab.coongyapay.transaction.enums.TransactionEntryType;
import com.flab.coongyapay.transaction.enums.TransactionStatus;
import com.flab.coongyapay.transaction.enums.TransactionType;
import com.flab.coongyapay.transaction.mapper.TransactionEntryMapper;
import com.flab.coongyapay.transaction.mapper.TransactionMapper;
import com.flab.coongyapay.transaction.mapper.dto.TransactionDto;
import com.flab.coongyapay.transaction.mapper.dto.TransactionEntryDto;
import com.flab.coongyapay.transfer.mapper.dto.TransferDetailDto;
import com.flab.coongyapay.user.mapper.UserMapper;
import com.flab.coongyapay.user.mapper.dto.UserDto;
import com.flab.coongyapay.wallet.mapper.WalletMapper;
import com.flab.coongyapay.wallet.mapper.dto.WalletDto;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.boot.test.autoconfigure.MybatisTest;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;

@MybatisTest
class TransferMapperTest {

    private static final BigDecimal AMOUNT = BigDecimal.valueOf(50_000);

    @Autowired private TransferMapper transferMapper;
    @Autowired private TransactionMapper transactionMapper;
    @Autowired private TransactionEntryMapper transactionEntryMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private WalletMapper walletMapper;

    private UserDto sender;
    private UserDto receiver;
    private WalletDto senderWallet;
    private WalletDto receiverWallet;

    @BeforeEach
    void setUp() {
        sender = saveUser("김쿵야");
        receiver = saveUser("샐리박");
        senderWallet = saveWallet(sender.getId());
        receiverWallet = saveWallet(receiver.getId());
    }

    @Test
    void findDetailByIdAndUserId_지급인이_조회하면_양쪽_당사자를_반환() {
        Long transferId = saveTransfer();

        TransferDetailDto detail = transferMapper.findDetailByIdAndUserId(transferId, sender.getId()).orElseThrow();

        Assertions.assertThat(detail.getTransferId()).isEqualTo(transferId);
        Assertions.assertThat(detail.getStatus()).isEqualTo(TransactionStatus.COMPLETED.name());
        Assertions.assertThat(detail.getAmount()).isEqualByComparingTo(AMOUNT);
        Assertions.assertThat(detail.getCompletedAt()).isNotNull();
        Assertions.assertThat(detail.getSenderUserId()).isEqualTo(sender.getId());
        Assertions.assertThat(detail.getSenderName()).isEqualTo("김쿵야");
        Assertions.assertThat(detail.getReceiverUserId()).isEqualTo(receiver.getId());
        Assertions.assertThat(detail.getReceiverName()).isEqualTo("샐리박");
    }

    @Test
    void findDetailByIdAndUserId_수취인도_조회할_수_있다() {
        Long transferId = saveTransfer();

        Assertions.assertThat(transferMapper.findDetailByIdAndUserId(transferId, receiver.getId())).isPresent();
    }

    @Test
    void findDetailByIdAndUserId_제3자는_조회할_수_없다() {
        Long transferId = saveTransfer();
        UserDto stranger = saveUser("이남남");

        Assertions.assertThat(transferMapper.findDetailByIdAndUserId(transferId, stranger.getId())).isEmpty();
    }

    @Test
    void findDetailByIdAndUserId_송금이_아닌_거래는_조회하지_않는다() {
        TransactionDto charge = new TransactionDto(null, senderWallet.getId(), 1L, TransactionType.CHARGE.name(), null,
                AMOUNT, TransactionStatus.COMPLETED.name(), "쿵야", null, null, null);
        transactionMapper.insert(charge);
        transactionEntryMapper.insert(new TransactionEntryDto(null, charge.getId(), senderWallet.getId(),
                TransactionEntryType.CREDIT.name(), AMOUNT, AMOUNT, 1L, null));

        Assertions.assertThat(transferMapper.findDetailByIdAndUserId(charge.getId(), sender.getId())).isEmpty();
    }

    private Long saveTransfer() {
        TransactionDto transfer = new TransactionDto(null, senderWallet.getId(), null, TransactionType.TRANSFER.name(), null,
                AMOUNT, TransactionStatus.COMPLETED.name(), "쿵야점심", null, null, null);
        transactionMapper.insertCompletedTransfer(transfer);
        transactionEntryMapper.insert(new TransactionEntryDto(null, transfer.getId(), senderWallet.getId(),
                TransactionEntryType.DEBIT.name(), AMOUNT, BigDecimal.ZERO, 1L, null));
        transactionEntryMapper.insert(new TransactionEntryDto(null, transfer.getId(), receiverWallet.getId(),
                TransactionEntryType.CREDIT.name(), AMOUNT, AMOUNT, 1L, null));
        return transfer.getId();
    }

    private UserDto saveUser(String name) {
        UserDto user = new UserDto(null, System.nanoTime() + "@coongya.com", name);
        userMapper.insert(user);
        return user;
    }

    private WalletDto saveWallet(Long userId) {
        WalletDto wallet = new WalletDto(null, userId, BigDecimal.ZERO, 0);
        walletMapper.insert(wallet);
        return wallet;
    }
}
