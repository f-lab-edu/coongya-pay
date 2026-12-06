package com.flab.coongyapay.transfer.controller;

import com.flab.coongyapay.auth.userdetails.CustomUserDetails;
import com.flab.coongyapay.transfer.controller.dto.ReceiverLookupRequest;
import com.flab.coongyapay.transfer.controller.dto.ReceiverLookupResponse;
import com.flab.coongyapay.transfer.controller.dto.TransferDetailResponse;
import com.flab.coongyapay.transfer.controller.dto.TransferRequest;
import com.flab.coongyapay.transfer.service.TransferResult;
import com.flab.coongyapay.transfer.service.TransferService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.net.URI;

@RestController
@RequiredArgsConstructor
public class TransferController {

    private static final String TRANSFER_LOCATION_PREFIX = "/api/v1/transfers/";

    private final TransferService transferService;

    @PostMapping("/api/v1/transfers")
    public ResponseEntity<?> transfer(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody TransferRequest request) {

        // 1. 송금 서비스 호출
        TransferResult result = transferService.transfer(userDetails.getUser(), idempotencyKey, request);
        URI location = URI.create(TRANSFER_LOCATION_PREFIX + result.getTransferId());

        // 2. 서비스 호출 결과에 따른 응답 변환 (성공만 캐시되므로 재생 응답도 항상 201)
        if (result.isReplayed()) {
            return ResponseEntity.status(result.getHttpStatus())
                    .location(location)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(result.getResponseBody());
        }

        return ResponseEntity.created(location)
                .body(result.getResponse());
    }

    @GetMapping("/api/v1/transfers/{transferId}")
    public TransferDetailResponse getTransfer(@AuthenticationPrincipal CustomUserDetails userDetails, @PathVariable Long transferId) {
        return transferService.getTransfer(userDetails.getUser().getId(), transferId);
    }

    @PostMapping("/api/v1/transfers/receivers/lookup")
    public ReceiverLookupResponse lookupReceiver(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @Valid @RequestBody ReceiverLookupRequest request) {
        return transferService.lookupReceiver(userDetails.getUser().getId(), request.getEmail());
    }
}
