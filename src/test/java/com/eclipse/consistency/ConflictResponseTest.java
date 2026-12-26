package com.eclipse.consistency;

import com.eclipse.domain.post.entity.Post;
import com.eclipse.global.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.bind.annotation.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ConflictResponseTest {
    @RestController static class Probe {
        @GetMapping("/conflict") public void conflict() { throw new ObjectOptimisticLockingFailureException(Post.class, 10L); }
    }
    @Test void conflictUsesExistingApiEnvelopeAnd409() throws Exception {
        standaloneSetup(new Probe()).setControllerAdvice(new GlobalExceptionHandler()).build()
                .perform(get("/conflict")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.isSuccess").value(false)).andExpect(jsonPath("$.code").value("POST4091"));
    }
}
