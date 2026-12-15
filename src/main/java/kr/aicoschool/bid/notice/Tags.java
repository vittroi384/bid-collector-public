package kr.aicoschool.bid.notice;

/**
 * 공고에 붙이는 표시. 화면 필터와 순위가 이 말에 기대므로 수집기는 여기 있는 것만 쓴다.
 * 새 표시가 필요하면 여기에 먼저 더한다.
 */
public final class Tags {

    /** 참가 가능 지역이 강원으로 제한된 공고 (우리 회사가 유리) */
    public static final String GANGWON_ONLY = "강원제한";
    /** 지역 제한이 없거나 강원을 포함한 전국 공고 */
    public static final String NATIONWIDE = "전국";
    /** 강원 지역 사업·기관 (지원사업 지역 태그, 강원 기관 공고) */
    public static final String GANGWON = "강원";
    /** 수의계약·소액수의견적 등 작은 회사가 낼 만한 계약 방식 */
    public static final String SMALL_CONTRACT = "소액수의";
    /** 사전심사·지명경쟁·기술평가·협상 등 작은 회사에 어려운 방식 */
    public static final String HARD = "고난도";
    /**
     * 강원 교육 기관이 낸 공고: 강원특별자치도교육청·직속기관, 강원 교육지원청 17곳, 강원 초·중·고·특수학교.
     * 대학교(강원대학교 등)와 대학 병원은 넣지 않는다(12-14 정함, 사용자가 바꾸자고 하면 GangwonEdu 를 고친다)
     */
    public static final String GANGWON_EDU = "강원교육";
    /** 강원정보문화산업진흥원 공고 (나라장터 기관코드 B554784) */
    public static final String GICA = "GICA";
    /** SW 사업 대상 (사전규격 swBizObjYn) */
    public static final String SW_BIZ = "SW사업";
    /** 사전규격 공개 (본공고 전) */
    public static final String PRESPEC = "사전규격";
    /** 취소된 공고 (화면 기본 목록에서 숨김) */
    public static final String CANCELED = "취소";
    /** 정정·변경된 공고 (차수가 올라감) */
    public static final String AMENDED = "정정";
    /** 마감일을 그림 글자 읽기(OCR)로 찾음: 틀릴 수 있으니 원문에서 확인 */
    public static final String DEADLINE_CHECK = "마감 확인 필요";
    /** 면허·참가 지역 제한을 회사 정보와 맞춰 보니 낼 수 있음(company.Eligibility) */
    public static final String ELIGIBLE = "자격 맞음";
    /** 면허·참가 지역 제한 때문에 낼 수 없음 */
    public static final String INELIGIBLE = "자격 없음";
    /** 면허 제한이 있는데 회사 면허를 아직 안 적어 판정 못 함 */
    public static final String LICENSE_CHECK = "면허 확인";

    private Tags() {
    }
}
