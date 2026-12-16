package kr.aicoschool.bid.ai;

/** AI 를 못 쓰거나(키 없음·예산 다 씀) 응답이 쓸 수 없을 때. 메시지는 화면에 그대로 보여도 되는 말. */
public class AiException extends RuntimeException {

    public AiException(String message) {
        super(message);
    }

    public AiException(String message, Throwable cause) {
        super(message, cause);
    }
}
