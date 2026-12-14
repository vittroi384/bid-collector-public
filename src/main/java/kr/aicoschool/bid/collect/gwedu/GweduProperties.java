package kr.aicoschool.bid.collect.gwedu;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * 강원 교육청 게시판 수집 설정.
 * skip: 건너뛸 교육지원청 이름(GweduBoards 의 name, 예: "홍천"). 오래 새 글이 없는 곳을 넣어 두고, 다시 받으려면 이름을 뺀다.
 */
@ConfigurationProperties("bid.gwedu")
public record GweduProperties(List<String> skip) {

    public GweduProperties {
        skip = skip == null ? List.of() : List.copyOf(skip);
    }
}
