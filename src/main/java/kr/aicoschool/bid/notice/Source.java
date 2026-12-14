package kr.aicoschool.bid.notice;

/** 공고를 가져오는 곳. DB 에는 이름 그대로 저장한다. */
public enum Source {
    G2B("나라장터"),
    G2B_PRESPEC("나라장터 사전규격"),
    BIZINFO("기업마당"),
    GOV24("보조금24"),
    MOEF("국고보조 공모"),
    KSTARTUP("K-Startup"),
    KOCCA("KOCCA"),
    MSIT("과기정통부"),
    GWD("강원도청"),
    GWTP("강원테크노파크"),
    /** 강원 교육지원청 입찰 게시판 + 도교육청 계약공개 공고보기 (docs/edu-boards.md) */
    GWEDU("강원 교육청"),
    /** 공고가 아니라 낙찰 결과(award 표)를 모은다. 공고 목록의 출처 고르기에는 안 나온다 */
    G2B_AWARD("나라장터 낙찰");

    private final String label;

    Source(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
