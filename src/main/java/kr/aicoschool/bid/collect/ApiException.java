package kr.aicoschool.bid.collect;

/** 공공 API 가 오류를 돌려줌. retryable=false 면(키 오류 등) 다시 불러도 소용없으니 재시도하지 않는다. */
public class ApiException extends RuntimeException {

    private final boolean retryable;

    public ApiException(String message, boolean retryable) {
        super(message);
        this.retryable = retryable;
    }

    public boolean retryable() {
        return retryable;
    }
}
