package com.mdirfan.emailgenerator.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record EmailRequest(
        @NotBlank @Size(max = 1000) String purpose,
        @JsonProperty("recipient_name") @NotBlank @Size(max = 100) String recipientName,
        @NotBlank @Size(max = 40) String tone) {

    @Override
    public String toString() {
        return "EmailRequest[redacted]";
    }
}
