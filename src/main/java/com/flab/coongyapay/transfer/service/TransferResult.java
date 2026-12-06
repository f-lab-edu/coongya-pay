package com.flab.coongyapay.transfer.service;

import com.flab.coongyapay.transfer.controller.dto.TransferResponse;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public class TransferResult {

    private final Long transferId;
    private final TransferResponse response;
    private final boolean replayed;
    private final Integer httpStatus;
    private final String responseBody;

    public static TransferResult fresh(TransferResponse response) {
        return new TransferResult(response.getTransferId(), response, false, null, null);
    }

    public static TransferResult replay(Long transferId, int httpStatus, String responseBody) {
        return new TransferResult(transferId, null, true, httpStatus, responseBody);
    }
}
