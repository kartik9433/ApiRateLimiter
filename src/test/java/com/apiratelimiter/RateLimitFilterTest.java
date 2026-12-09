package com.apiratelimiter;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class RateLimitFilterTest {
    private final UserQuotaRepository quotas = mock(UserQuotaRepository.class);
    private final RedisTokenBucket bucket = mock(RedisTokenBucket.class);
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        var filter = new RateLimitFilter(quotas, bucket, new RejectedRequest(new ObjectMapper()));
        mvc = MockMvcBuilders.standaloneSetup(new DemoController()).addFilters(filter).build();
    }

    @Test
    void allowsThenRejectsWithRetryAfter() throws Exception {
        when(quotas.findLimit("user1")).thenReturn(Optional.of(1));
        when(bucket.consume("user1", 1)).thenReturn(
                new RateLimitDecision(true, 0, 0), new RateLimitDecision(false, 0, 32));

        mvc.perform(get("/api/v1/user").header("X-User-Id", "user1"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-RateLimit-Remaining", "0"));
        mvc.perform(get("/api/v1/user").header("X-User-Id", "user1"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "32"));
    }

    @Test
    void rejectsMissingAndUnknownUsers() throws Exception {
        mvc.perform(get("/api/v1/user")).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/user").header("X-User-Id", "unknown"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(bucket);
    }

    @Test
    void keepsV2AvailableIndependentlyOfStorage() throws Exception {
        mvc.perform(get("/api/v2/user")).andExpect(status().isOk());
        verifyNoInteractions(quotas, bucket);
    }

    @Test
    void returnsServiceUnavailableWhenQuotaStorageFails() throws Exception {
        when(quotas.findLimit("user1")).thenThrow(new DataAccessResourceFailureException("offline"));
        mvc.perform(get("/api/v1/user").header("X-User-Id", "user1"))
                .andExpect(status().isServiceUnavailable());
        verifyNoInteractions(bucket);
    }
}
