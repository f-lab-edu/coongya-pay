package com.flab.coongyapay.transfer.mapper.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class TransferDetailDto {
    private Long transferId;
    private String status;
    private BigDecimal amount;
    private String remark;
    private LocalDateTime completedAt;
    private Long senderUserId;
    private String senderName;
    private Long receiverUserId;
    private String receiverName;
}
