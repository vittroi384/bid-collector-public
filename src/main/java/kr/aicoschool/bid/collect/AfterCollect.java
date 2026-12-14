package kr.aicoschool.bid.collect;

/** 출처를 다 돈 뒤 한 번 할 일(예: 여러 출처 같은 공고 묶기). 실패해도 수집 결과에는 영향 없음. */
public interface AfterCollect {

    void afterCollect();
}
