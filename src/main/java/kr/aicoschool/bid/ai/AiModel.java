package kr.aicoschool.bid.ai;

/**
 * AI 호출 한 번(실제 Claude 는 ClaudeModel, 시험은 가짜). 예산·기록·지표는 AiService 가 맡는다.
 * 답은 type 모양의 JSON(구조화 출력)으로 받는다.
 */
public interface AiModel {

    boolean available();

    <T> Reply<T> call(String model, String system, String user, long maxTokens, Class<T> type);

    record Reply<T>(T value, long inputTokens, long outputTokens, long cacheReadTokens, long cacheWriteTokens) {
    }
}
