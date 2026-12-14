package kr.aicoschool.bid.deal;

/**
 * 영업 진행 단계. 관심 → 검토중 → 제출 → 수주 / 탈락, 어느 단계에서든 포기.
 * 잘못 옮긴 것을 되돌릴 수 있게 앞뒤 이동은 자유롭게 두고, 결과(수주·탈락)만 "제출" 다음에 오게 막는다
 * → 수주율 = 수주 / (수주 + 탈락) 이 낸 것만 센다.
 */
public enum DealStatus {
    INTEREST("관심"),
    REVIEW("검토중"),
    SUBMITTED("제출"),
    WON("수주"),
    LOST("탈락"),
    DROPPED("포기");

    private final String label;

    DealStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public boolean isResult() {
        return this == WON || this == LOST;
    }

    public boolean isClosed() {
        return this == WON || this == LOST || this == DROPPED;
    }

    /** from 에서 to 로 옮길 수 있는지. 안 되면 이유(해요체), 되면 null. */
    public static String whyNot(DealStatus from, DealStatus to) {
        if (from == to) {
            return "이미 " + to.label() + " 단계예요";
        }
        if (to.isResult() && from != SUBMITTED && !from.isResult()) {
            return to.label() + "는 제출한 뒤에만 고를 수 있어요";
        }
        return null;
    }
}
