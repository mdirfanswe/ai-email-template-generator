package com.mdirfan.emailgenerator;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"ai.api-key=", "ai.api-url=", "ai.model="})
class EmailGeneratorApplicationTests {

    @Autowired
    private WebApplicationContext context;

    @Test
    void contextLoads() {
    }

    @Test
    void returnsServiceUnavailableWithoutProviderConfiguration() throws Exception {
        MockMvcBuilders.webAppContextSetup(context).build()
                .perform(post("/api/v1/emails/generate").contentType(MediaType.APPLICATION_JSON).content("""
                        {"purpose":"Confirm receipt of a request","recipient_name":"Jordan","tone":"warm"}
                        """))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("ai_not_configured"));
    }
}
