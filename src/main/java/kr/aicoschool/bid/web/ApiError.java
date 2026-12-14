package kr.aicoschool.bid.web;

import org.springframework.http.HttpStatus;

/** 화면에 그대로 보여 줄 수 있는 오류(해요체). */
public class ApiError extends RuntimeException {

    private final HttpStatus status;

    public ApiError(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus status() {
        return status;
    }
}
