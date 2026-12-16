package com.cartati.merchant;

import com.cartati.merchant.exception.GlobalExceptionHandler;
import com.cartati.merchant.transaction.SwitchCallException;
import org.junit.jupiter.api.Test;
import org.springframework.http.ProblemDetail;
import static org.assertj.core.api.Assertions.assertThat;

public class GlobalExceptionHandlerTest {

    @Test
    void switchCallException_retourne_503_avec_code_SWITCH_UNAVAILABLE() {
        SwitchCallException ex = new SwitchCallException("uuid-123", new RuntimeException("timeout"));
        ProblemDetail problem = new GlobalExceptionHandler().handleSwitchTimeout(ex);

        assertThat(problem.getStatus()).isEqualTo(503);
        assertThat(problem.getProperties()).containsEntry("code", "SWITCH_UNAVAILABLE");
    }
}
