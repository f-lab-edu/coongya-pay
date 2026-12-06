package com.flab.coongyapay.transfer.assembler;

import com.flab.coongyapay.transfer.domain.TransferDetail;
import com.flab.coongyapay.transfer.mapper.dto.TransferDetailDto;
import org.springframework.stereotype.Component;

@Component
public class TransferDetailAssembler {

    public TransferDetail toDomain(TransferDetailDto dto) {
        return TransferDetail.from(dto.getTransferId(), dto.getStatus(), dto.getAmount(), dto.getRemark(), dto.getCompletedAt(),
                dto.getSenderUserId(), dto.getSenderName(), dto.getReceiverUserId(), dto.getReceiverName());
    }
}
