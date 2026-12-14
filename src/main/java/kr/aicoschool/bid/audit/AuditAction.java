package kr.aicoschool.bid.audit;

/** 활동 기록에 남기는 일. DB 에는 이름 그대로 저장한다. */
public enum AuditAction {
    LOGIN("로그인"),
    LOGIN_FAILED("로그인 실패"),
    DEAL_CREATE("관심 등록"),
    DEAL_STATUS("단계 변경"),
    DEAL_EDIT("담당·금액·마감 수정"),
    NOTE_ADD("메모"),
    KEYWORD_ADD("키워드 추가"),
    KEYWORD_DELETE("키워드 삭제"),
    KEYWORD_REAPPLY("키워드 다시 적용"),
    USER_CREATE("계정 만들기"),
    USER_UPDATE("계정 수정"),
    COLLECT_RUN("지금 수집"),
    EXPORT("엑셀 내보내기");

    private final String label;

    AuditAction(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
