package com.flab.coongyapay.transfer.repository;

import com.flab.coongyapay.transfer.assembler.TransferDetailAssembler;
import com.flab.coongyapay.transfer.domain.TransferDetail;
import com.flab.coongyapay.transfer.mapper.TransferMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
@RequiredArgsConstructor
public class TransferRepository {

    private final TransferMapper transferMapper;
    private final TransferDetailAssembler transferDetailAssembler;

    public Optional<TransferDetail> findDetailByIdAndUserId(Long id, Long userId) {
        return transferMapper.findDetailByIdAndUserId(id, userId).map(transferDetailAssembler::toDomain);
    }
}
