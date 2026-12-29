package com.mdirfan.emailgenerator.service;

import com.mdirfan.emailgenerator.client.AIClient;
import com.mdirfan.emailgenerator.dto.EmailRequest;
import com.mdirfan.emailgenerator.dto.EmailResponse;
import org.springframework.stereotype.Service;

@Service
public class EmailService {

    private final PromptBuilder promptBuilder;
    private final AIClient aiClient;

    public EmailService(PromptBuilder promptBuilder, AIClient aiClient) {
        this.promptBuilder = promptBuilder;
        this.aiClient = aiClient;
    }

    public EmailResponse generate(EmailRequest request) {
        return aiClient.generate(promptBuilder.build(request));
    }
}
