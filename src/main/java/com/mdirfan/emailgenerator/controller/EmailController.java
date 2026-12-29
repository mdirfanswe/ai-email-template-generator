package com.mdirfan.emailgenerator.controller;

import com.mdirfan.emailgenerator.dto.EmailRequest;
import com.mdirfan.emailgenerator.dto.EmailResponse;
import com.mdirfan.emailgenerator.service.EmailService;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/emails")
public class EmailController {

    private final EmailService emailService;

    public EmailController(EmailService emailService) {
        this.emailService = emailService;
    }

    @PostMapping(path = "/generate", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public EmailResponse generate(@Valid @RequestBody EmailRequest request) {
        return emailService.generate(request);
    }
}
