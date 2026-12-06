package com.flab.coongyapay.transfer.mapper;

import com.flab.coongyapay.transfer.mapper.dto.TransferDetailDto;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.Optional;

@Mapper
public interface TransferMapper {

    Optional<TransferDetailDto> findDetailByIdAndUserId(@Param("id") Long id, @Param("userId") Long userId);
}
