package org.calcount.worker.kafka;

import static org.assertj.core.api.Assertions.assertThat;

import org.calcount.messages.ErrorCode;
import org.calcount.worker.claude.ClaudeRejectedException;
import org.calcount.worker.claude.ClaudeUnavailableException;
import org.calcount.worker.client.PhotoRejectedException;
import org.calcount.worker.food.FoodServiceUnavailableException;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.listener.ListenerExecutionFailedException;

class ErrorCodesTest {

    private static ListenerExecutionFailedException wrapped(Throwable cause) {
        return new ListenerExecutionFailedException("Listener failed", cause);
    }

    @Test
    void foodServiceOutageIsRetryableEvenWhenSpringKafkaWrapsIt() {
        var error = ErrorCodes.from(wrapped(new FoodServiceUnavailableException("down", null)));

        assertThat(error.code()).isEqualTo(ErrorCode.FOOD_SERVICE_UNAVAILABLE);
        assertThat(error.retryable()).isTrue();
    }

    @Test
    void claudeOutageIsRetryable() {
        var error = ErrorCodes.from(wrapped(new RuntimeException("tool failed",
                new ClaudeUnavailableException("Anthropic answered 529", null))));

        assertThat(error.code()).isEqualTo(ErrorCode.LLM_UNAVAILABLE);
        assertThat(error.retryable()).isTrue();
        assertThat(error.detail()).contains("529");
    }

    @Test
    void aRefusedRequestIsInternalAndNotRetryableAndSaysWhy() {
        var error = ErrorCodes.from(wrapped(new ClaudeRejectedException("Anthropic rejected the request with 401", null)));

        assertThat(error.code()).isEqualTo(ErrorCode.INTERNAL);
        assertThat(error.retryable()).isFalse();
        assertThat(error.detail()).isEqualTo("ClaudeRejectedException: Anthropic rejected the request with 401");
    }

    @Test
    void otherNonRetryableFailuresReportTheirOwnMessageNotTheWrapper() {
        var error = ErrorCodes.from(wrapped(new PhotoRejectedException("The photo is larger than 5 MB", null)));

        assertThat(error.detail()).contains("PhotoRejectedException").contains("5 MB")
                .doesNotContain("ListenerExecutionFailedException");
    }

    @Test
    void anUnknownFailureNeverLeaksItsMessage() {
        var error = ErrorCodes.from(wrapped(new IllegalStateException("contains user text: plátano")));

        assertThat(error.code()).isEqualTo(ErrorCode.INTERNAL);
        assertThat(error.detail()).isEqualTo("unexpected IllegalStateException").doesNotContain("plátano");
    }
}
