package com.flab.coongyapay.transfer.controller.dto;

import jakarta.validation.constraints.*;
import lombok.*;

import java.math.BigDecimal;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class TransferRequest {

    @NotBlank(message = "FIELD_REQUIRED")
    @Email(message = "INVALID_EMAIL_FORMAT")
    private String receiverEmail;

    @NotNull(message = "FIELD_REQUIRED")
    @DecimalMin(value = "1", message = "INVALID_TRANSFER_AMOUNT")
    @DecimalMax(value = "2000000", message = "INVALID_TRANSFER_AMOUNT")
    @Digits(integer = 15, fraction = 0, message = "INVALID_TRANSFER_AMOUNT")
    private BigDecimal amount;

    @Size(min = 1, max = 7, message = "INVALID_REMARK_LENGTH")
    private String remark;

    @NotBlank(message = "FIELD_REQUIRED")
    @Pattern(regexp = "^\\d{6}$", message = "INVALID_TRANSFER_PIN_FORMAT")
    private String transferPin;
}
