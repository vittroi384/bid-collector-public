package kr.aicoschool.bid.link;

import kr.aicoschool.bid.notice.Source;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** 원본 모양은 실제 수집 원본(12-14 실데이터 DB)에서 필요한 필드만 옮긴 것. */
class AttachmentsTest {

    @Test
    void 나라장터_공고_첨부와_표준공고서_중복_제거() {
        String raw = """
                {"bidNtceNo":"R26BK01884293",
                 "ntceSpecDocUrl1":"https://www.g2b.go.kr/pn/pnp/pnpe/UntyAtchFile/downloadFile.do?bidPbancNo=R26BK01884293&bidPbancOrd=000&fileType=&fileSeq=1&prcmBsneSeCd=02",
                 "ntceSpecDocUrl2":"https://www.g2b.go.kr/pn/pnp/pnpe/UntyAtchFile/downloadFile.do?bidPbancNo=R26BK01884293&bidPbancOrd=000&fileType=&fileSeq=2&prcmBsneSeCd=02",
                 "ntceSpecDocUrl3":"","ntceSpecFileNm1":"(Re-bid) Bid Summary (ADD-26-019, R26080JF)-Urgent.docx",
                 "ntceSpecFileNm2":"(Re-bid) Invitation for Bid (ADD-26-019, R26080JF)-Urgent.docx","ntceSpecFileNm3":"",
                 "stdNtceDocUrl":"https://www.g2b.go.kr/pn/pnp/pnpe/UntyAtchFile/downloadFile.do?bidPbancNo=R26BK01884293&bidPbancOrd=000&fileType=&fileSeq=2&prcmBsneSeCd=02"}""";
        var list = Attachments.of(Source.G2B, raw);
        assertThat(list).hasSize(2);
        assertThat(list.getFirst().name()).isEqualTo("(Re-bid) Bid Summary (ADD-26-019, R26080JF)-Urgent.docx");
        assertThat(list.getFirst().ext()).isEqualTo("docx");
        assertThat(list.get(1).url()).endsWith("fileSeq=2&prcmBsneSeCd=02");
    }

    @Test
    void 사전규격은_이름이_없어_규격서_번호로() {
        String raw = """
                {"bfSpecRgstNo":"R26BD00312726",
                 "specDocFileUrl1":"https://www.g2b.go.kr/pn/pnz/pnza/UntyAtchFile/downloadFile.do?bfSpecRegNo=R26BD00312726&fileType=BFDTL&fileSeq=1",
                 "specDocFileUrl2":"","specDocFileUrl3":""}""";
        var list = Attachments.of(Source.G2B_PRESPEC, raw);
        assertThat(list).singleElement().satisfies(a -> {
            assertThat(a.name()).isEqualTo("규격서 1");
            assertThat(a.ext()).isNull();
        });
    }

    @Test
    void 기업마당은_골뱅이로_여러_개_그리고_본문_파일() {
        String raw = """
                {"flpthNm":"https://www.bizinfo.go.kr/cmm/fms/getImageFile.do?atchFileId=FILE_1&fileSn=0@https://www.bizinfo.go.kr/cmm/fms/getImageFile.do?atchFileId=FILE_1&fileSn=1",
                 "fileNm":"붙임2._지원신청_제출양식.hwp@붙임3._지원방침.hwp",
                 "printFlpthNm":"https://www.bizinfo.go.kr/cmm/fms/getImageFile.do?atchFileId=FILE_2&fileSn=0","printFileNm":"체납액 징수특례 제도.hwp"}""";
        var list = Attachments.of(Source.BIZINFO, raw);
        assertThat(list).extracting(Attachments.Attachment::name)
                .containsExactly("붙임2._지원신청_제출양식.hwp", "붙임3._지원방침.hwp", "체납액 징수특례 제도.hwp");
        assertThat(list).extracting(Attachments.Attachment::ext).containsOnly("hwp");
    }

    @Test
    void 과기정통부_files_배열() {
        String raw = """
                {"subject":"공고","files":[{"file":{"fileName":"공고문.hwpx","fileUrl":"https://www.msit.go.kr/ssm/file/fileDown.do?atchFileNo=55547&fileOrd=1"}},
                 {"file":{"fileName":"공고문.pdf","fileUrl":"https://www.msit.go.kr/ssm/file/fileDown.do?atchFileNo=55547&fileOrd=2"}}]}""";
        assertThat(Attachments.of(Source.MSIT, raw)).extracting(Attachments.Attachment::ext).containsExactly("hwpx", "pdf");
    }

    @Test
    void http_주소가_아니면_버리고_JSON이_아니면_빈_목록() {
        String raw = "{\"ntceSpecDocUrl1\":\"javascript:alert(1)\",\"ntceSpecFileNm1\":\"x.pdf\"}";
        assertThat(Attachments.of(Source.G2B, raw)).isEmpty();
        assertThat(Attachments.of(Source.GWTP, "<tr><td>html</td></tr>")).isEmpty();
        assertThat(Attachments.of(Source.G2B, "{깨진")).isEmpty();
        assertThat(Attachments.of(Source.KOCCA, "{\"title\":\"x\"}")).isEmpty();
    }
}
