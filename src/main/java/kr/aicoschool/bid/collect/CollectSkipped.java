package kr.aicoschool.bid.collect;

/** 이번 수집을 실패가 아니라 "건너뜀"으로 남길 때(예: 활용신청 승인 전). 구간은 옮기지 않는다. */
public class CollectSkipped extends RuntimeException {

    public CollectSkipped(String message) {
        super(message);
    }
}
