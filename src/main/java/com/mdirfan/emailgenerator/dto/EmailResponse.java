package com.mdirfan.emailgenerator.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record EmailResponse(
        @NotBlank @Size(max = 120) @Pattern(regexp = "[^\\p{Cc}\\p{Zl}\\p{Zp}]+") String subject,
        @NotBlank @Size(max = 1500) String body) {

    @Override
    public String toString() {
        return "EmailResponse[redacted]";
    }
}
