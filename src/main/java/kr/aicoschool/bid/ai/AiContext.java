package kr.aicoschool.bid.ai;

import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import kr.aicoschool.bid.company.CompanyProfile;
import kr.aicoschool.bid.company.CompanyProfileStore;

/**
 * AI 에게 주는 회사 정보와 지시(system). 회사 정보는 "회사 정보" 화면의 AI 참고 글(company_profile.ai_context)
 * + 면허·참가 지역. 나중에 구글 드라이브 문서를 붙이면 여기서 같이 넣는다.
 */
@Component
public class AiContext {

    /** 참고 글이 비었을 때. 화면에서 채우라고 안내한다. */
    static final String DEFAULT_ABOUT = "(예시) 교육·IT 회사. 회사 정보 화면에서 자세히 적어 주세요";

    // 공개판: 실제 운영 지시문 대신 짧은 예시. 구조(회사 정보 + 규칙 + 할 일)만 같다
    static final String RULES = """
            규칙(예시): 적힌 사실만 쓰고, 모르는 값은 "[확인 필요]".""";

    private final CompanyProfileStore profiles;
    private final JdbcTemplate jdbc;

    public AiContext(CompanyProfileStore profiles, JdbcTemplate jdbc) {
        this.profiles = profiles;
        this.jdbc = jdbc;
    }

    public String about() {
        List<String> v = jdbc.queryForList("select ai_context from company_profile where id = 1", String.class);
        return v.isEmpty() || v.getFirst() == null ? "" : v.getFirst();
    }

    public void saveAbout(String text) {
        jdbc.update("update company_profile set ai_context = ? where id = 1", text == null ? "" : text.strip());
    }

    String company() {
        CompanyProfile p = profiles.get();
        String about = about();
        return "<우리 회사>\n" + (about.isBlank() ? DEFAULT_ABOUT : about)
                + (p.licenses().isEmpty() ? "" : "\n보유 면허·업종: " + String.join(", ", p.licenses()))
                + (p.regions().isEmpty() ? "" : "\n참가 가능 지역: " + String.join(", ", p.regions()))
                + "\n</우리 회사>";
    }

    String screenSystem() {
        return "(예시) 공고 목록을 보고 회사가 검토할 만한지 pass 로 답해.\n" + company() + "\n" + RULES;
    }

    String judgeSystem() {
        return "(예시) 공고문을 읽고 0~100 점수와 추천/검토/제외로 판단해.\n" + company() + "\n" + RULES;
    }

    String draftSystem() {
        return "(예시) 서식 빈 칸에 넣을 값과 제안서 초안을 써.\n" + company() + "\n" + RULES;
    }
}
