package com.flab.coongyapay.fds;

import java.math.BigDecimal;

public record FdsContext(Long senderUserId, Long receiverUserId, BigDecimal amount) {
}
