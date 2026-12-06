package com.flab.coongyapay.transfer;

import com.flab.coongyapay.auth.userdetails.CustomUserDetails;
import com.flab.coongyapay.transaction.domain.Transaction;
import com.flab.coongyapay.transaction.domain.TransactionEntry;
import com.flab.coongyapay.transaction.enums.TransactionStatus;
import com.flab.coongyapay.transaction.repository.TransactionEntryRepository;
import com.flab.coongyapay.transaction.repository.TransactionRepository;
import com.flab.coongyapay.user.domain.User;
import com.flab.coongyapay.user.domain.UserPassword;
import com.flab.coongyapay.user.repository.UserRepository;
import com.flab.coongyapay.user.service.SignupTransaction;
import com.flab.coongyapay.wallet.domain.Wallet;
import com.flab.coongyapay.wallet.repository.WalletRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.math.BigDecimal;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 송금 테스트용 회원·지갑 준비. 잔액은 원장(CHARGE + CREDIT)을 거쳐 채워서 내부 대사 불변식이 깨지지 않게 한다.
 */
@TestComponent
@RequiredArgsConstructor
public class TransferTestFixture {

    public static final String PIN = "123456";
    public static final String WRONG_PIN = "654321";

    private static final AtomicLong SEQUENCE = new AtomicLong();

    private final SignupTransaction signupTransaction;
    private final UserRepository userRepository;
    private final WalletRepository walletRepository;
    private final TransactionRepository transactionRepository;
    private final TransactionEntryRepository transactionEntryRepository;
    private final PasswordEncoder passwordEncoder;

    private String pinHash;

    public User signup(String name) {
        String email = "transfer-" + System.nanoTime() + "-" + SEQUENCE.incrementAndGet() + "@coongya.com";
        signupTransaction.persistSignup(email, name, "password-hash", pinHash());
        return userRepository.findByEmail(email).orElseThrow();
    }

    public User signupWithBalance(String name, long balance) {
        User user = signup(name);
        if (balance > 0) {
            fund(user, balance);
        }
        return user;
    }

    public void fund(User user, long amount) {
        Wallet wallet = wallet(user);
        BigDecimal value = BigDecimal.valueOf(amount);
        Transaction charge = transactionRepository.save(Transaction.createCharge(wallet.getId(), null, value, "충전"));
        transactionRepository.updateStatus(charge.getId(), TransactionStatus.CREATED, TransactionStatus.COMPLETED, null);

        BigDecimal balanceAfter = wallet.getBalance().add(value);
        long sequence = wallet.getVersion() + 1;
        transactionEntryRepository.save(TransactionEntry.credit(charge.getId(), wallet.getId(), value, balanceAfter, sequence));
        walletRepository.updateBalanceAndVersion(wallet.getId(), balanceAfter, sequence);
    }

    public Wallet wallet(User user) {
        return walletRepository.findByUserId(user.getId()).orElseThrow();
    }

    public CustomUserDetails principal(User user) {
        return new CustomUserDetails(user, UserPassword.create(user.getId(), "password-hash"));
    }

    private String pinHash() {
        if (pinHash == null) {
            pinHash = passwordEncoder.encode(PIN);
        }
        return pinHash;
    }
}
