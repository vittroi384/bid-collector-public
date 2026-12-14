package kr.aicoschool.bid.collect;

import org.springframework.core.retry.RetryException;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.core.retry.RetryTemplate;

import java.time.Duration;
import java.util.function.Supplier;

/**
 * 공공 API 한 번 부르기를 감싼다. 일시적인 5xx·네트워크 오류는 2초 → 4초 → 8초 쉬고 다시(최대 3번).
 * 키 오류처럼 다시 해도 안 되는 오류는 바로 실패.
 */
public final class Retry {

    private static final RetryTemplate TEMPLATE = new RetryTemplate(RetryPolicy.builder()
            .maxRetries(3)
            .delay(Duration.ofSeconds(2))
            .multiplier(2)
            .predicate(e -> !(e instanceof ApiException api) || api.retryable())
            .build());

    private Retry() {
    }

    public static <T> T call(String what, Supplier<T> call) {
        try {
            return TEMPLATE.execute(call::get);
        } catch (RetryException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            throw new IllegalStateException(what + ": " + cause.getMessage(), cause);
        }
    }
}
