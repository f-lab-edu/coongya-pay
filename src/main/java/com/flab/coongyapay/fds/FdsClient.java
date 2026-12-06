package com.flab.coongyapay.fds;

public interface FdsClient {

    /**
     * 이상거래 탐지 (Phase 3에서 외부 AI 서버 HTTP 연동으로 교체될 수 있는 경계)
     * 반드시 DB 트랜잭션과 지갑 락 밖에서 호출한다.
     *
     * @return PASS: 진행, REVIEW: 진행 후 모니터링, BLOCK: 송금 차단
     */
    FdsResult evaluate(FdsContext context);
}
