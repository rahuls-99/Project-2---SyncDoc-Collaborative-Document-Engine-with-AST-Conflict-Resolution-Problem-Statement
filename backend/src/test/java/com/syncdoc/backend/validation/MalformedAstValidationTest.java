package com.syncdoc.backend.validation;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import com.syncdoc.backend.repository.ValidationFailureLogRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
@SpringBootTest
class MalformedAstValidationTest {
    @Autowired
    private WebApplicationContext context;
    @Autowired
    private ValidationFailureLogRepository failureLogRepository;
    private MockMvc mockMvc;
    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
    }
    @Test
    void rejectsTruncatedJsonAndRecordsAuditInDb() throws Exception {
        long beforeLogs = failureLogRepository.count();
        mockMvc.perform(put("/api/documents/DOC-64932D62CC")
                        .header("X-Document-Id", "DOC-64932D62CC")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"broken\""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_JSON"));
        assertThat(failureLogRepository.count()).isGreaterThanOrEqualTo(beforeLogs + 1);
    }
}
