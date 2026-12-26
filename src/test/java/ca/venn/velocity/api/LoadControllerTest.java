package ca.venn.velocity.api;

import ca.venn.velocity.service.LoadProcessingService;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.CannotCreateTransactionException;

import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class LoadControllerTest {
    private final LoadProcessingService loadProcessingService = mock();
    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new LoadController(loadProcessingService))
            .setControllerAdvice(new ApiExceptionHandler())
            .build();

    @ParameterizedTest
    @MethodSource
    void databaseFailureAsksTheClientToTryAgainWithoutDetails(RuntimeException failure) throws Exception {
        when(loadProcessingService.process(any())).thenThrow(failure);

        mockMvc.perform(post("/loads").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().string(not(containsString("db.internal"))));
    }

    static List<RuntimeException> databaseFailureAsksTheClientToTryAgainWithoutDetails() {
        return List.of(
                new CannotCreateTransactionException("db.internal refused the connection"),
                new DataAccessResourceFailureException("db.internal is down"),
                new CannotAcquireLockException("db.internal lock timeout"));
    }
}
