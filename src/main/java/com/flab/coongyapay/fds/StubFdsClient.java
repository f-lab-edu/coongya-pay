package com.flab.coongyapay.fds;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * FDS Phase 1 Stub. 항상 PASS를 반환한다.
 */
@Slf4j
@Component
public class StubFdsClient implements FdsClient {

    @Override
    public FdsResult evaluate(FdsContext context) {
        log.info("FDS evaluated: senderUserId={}, receiverUserId={}", context.senderUserId(), context.receiverUserId());
        return FdsResult.pass();
    }
}
