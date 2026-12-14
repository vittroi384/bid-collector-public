package kr.aicoschool.bid.collect;

import kr.aicoschool.bid.notice.NoticeDraft;

import java.util.List;

/**
 * 공고가 아닌 것(낙찰 결과 등)을 모아 자기 표에 직접 저장하는 수집기.
 * 정기 수집이 다른 출처와 같이 돌리고(구간·기록·실패 처리 같음), fetch 대신 collect 를 부른다.
 */
public interface StoringCollector extends SourceCollector {

    /** 구간 안의 것을 받아 저장하고 건수를 돌려준다. 이번에는 못 하는 상황이면 CollectSkipped. */
    IngestService.Counts collect(CollectWindow window);

    @Override
    default List<NoticeDraft> fetch(CollectWindow window) {
        return List.of();
    }
}
