package kr.aicoschool.bid.collect;

import kr.aicoschool.bid.notice.NoticeDraft;
import kr.aicoschool.bid.notice.Source;

import java.util.List;

/** 출처 하나. 새 출처는 이걸 구현한 빈 하나만 더하면 수집 목록에 들어간다. */
public interface SourceCollector {

    Source source();

    /** 키가 없으면 false → 이번 수집은 SKIPPED 로 기록하고 넘어간다. */
    boolean enabled();

    /** 구간을 받아 그 사이에 올라온 공고만 주는 출처면 true. 기업마당처럼 "지금 열린 공고 전부"면 false. */
    boolean usesWindow();

    List<NoticeDraft> fetch(CollectWindow window);
}
