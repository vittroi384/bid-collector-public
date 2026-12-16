package kr.aicoschool.bid.ai;

import java.util.List;

import org.springframework.stereotype.Component;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.models.messages.CacheControlEphemeral;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.StopReason;
import com.anthropic.models.messages.StructuredMessage;
import com.anthropic.models.messages.StructuredMessageCreateParams;
import com.anthropic.models.messages.TextBlockParam;

/**
 * Claude 호출(Anthropic 공식 Java SDK). 키(BID_ANTHROPIC_API_KEY)가 없으면 available() = false.
 * - system 은 캐시 표시를 붙인다(같은 회사 정보로 여러 번 부를 때 입력 비용이 줄어듦).
 * - 거절(refusal)·길이 초과는 AiException. SDK 가 일시 오류는 알아서 두 번 다시 시도한다.
 */
@Component
public class ClaudeModel implements AiModel {

    private final AiProperties props;
    private volatile AnthropicClient client;

    public ClaudeModel(AiProperties props) {
        this.props = props;
    }

    @Override
    public boolean available() {
        return props.hasKey();
    }

    @Override
    public <T> Reply<T> call(String model, String system, String user, long maxTokens, Class<T> type) {
        StructuredMessageCreateParams<T> params = MessageCreateParams.builder()
                .model(model)
                .maxTokens(maxTokens)
                .systemOfTextBlockParams(List.of(TextBlockParam.builder().text(system)
                        .cacheControl(CacheControlEphemeral.builder().build()).build()))
                .addUserMessage(user)
                .outputConfig(type)
                .build();
        StructuredMessage<T> res = client().messages().create(params);
        if (res.stopReason().filter(r -> r.equals(StopReason.REFUSAL)).isPresent()) {
            throw new AiException("AI 가 이 요청을 거절했어요. 원문을 직접 확인해 주세요");
        }
        if (res.stopReason().filter(r -> r.equals(StopReason.MAX_TOKENS)).isPresent()) {
            throw new AiException("AI 답이 너무 길어 중간에 끊겼어요");
        }
        T value = res.content().stream().flatMap(b -> b.text().stream()).findFirst()
                .map(t -> t.text())
                .orElseThrow(() -> new AiException("AI 답이 비어 있어요"));
        var u = res.usage();
        return new Reply<>(value, u.inputTokens(), u.outputTokens(),
                u.cacheReadInputTokens().orElse(0L), u.cacheCreationInputTokens().orElse(0L));
    }

    private AnthropicClient client() {
        if (client == null) {
            synchronized (this) {
                if (client == null) {
                    client = AnthropicOkHttpClient.builder().apiKey(props.apiKey()).build();
                }
            }
        }
        return client;
    }
}
