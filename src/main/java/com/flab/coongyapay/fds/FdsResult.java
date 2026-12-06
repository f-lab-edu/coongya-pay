package com.flab.coongyapay.fds;

public record FdsResult(FdsAction action) {

    public static FdsResult pass() {
        return new FdsResult(FdsAction.PASS);
    }

    public static FdsResult review() {
        return new FdsResult(FdsAction.REVIEW);
    }

    public static FdsResult block() {
        return new FdsResult(FdsAction.BLOCK);
    }

    public boolean isBlocked() {
        return action == FdsAction.BLOCK;
    }

    public boolean needsReview() {
        return action == FdsAction.REVIEW;
    }
}
