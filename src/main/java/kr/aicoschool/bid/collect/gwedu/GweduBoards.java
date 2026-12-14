package kr.aicoschool.bid.collect.gwedu;

import java.util.List;

/**
 * 강원 교육지원청 17곳의 입찰 게시판 (docs/edu-boards.md 2-2 표, 2026-12-14 조사).
 * 17곳이 같은 CMS 라 주소 규칙이 같다. s= 값은 호스트 이름과 다른 곳이 많아(원주 kwwje 등) 표 값을 그대로 쓴다.
 * 끄고 켜기는 설정(bid.gwedu.skip)에 이름을 넣고 빼서 한다. 여기 목록에서는 지우지 않는다.
 */
final class GweduBoards {

    /** 교육지원청 게시판 하나. name 은 "원주"·"속초양양" 처럼 지역 이름만 */
    record Board(String name, String host, String boardId, String m, String s) {

        String origin() {
            return "https://" + host;
        }

        /** 목록 첫 쪽(10건, 작성일 있음) */
        String listUrl() {
            return origin() + "/boardCnts/list.do?boardID=" + boardId + "&m=" + m + "&s=" + s + "&page=1";
        }

        /** RSS(최근 20건, 제목·링크만. 날짜·본문 없음) */
        String rssUrl() {
            return origin() + "/" + s + "/" + m + "/board/" + boardId + "/rss.do";
        }

        String viewUrl(String seq) {
            return origin() + "/boardCnts/view.do?boardID=" + boardId + "&boardSeq=" + seq + "&lev=0&m=" + m + "&s=" + s;
        }

        String organization() {
            return "강원특별자치도" + name + "교육지원청";
        }
    }

    static final List<Board> ALL = List.of(
            new Board("춘천", "gwcce.gwe.go.kr", "2714", "0402", "gwcce"),
            new Board("원주", "gwwjed.gwe.go.kr", "2773", "0105", "kwwje"),
            new Board("강릉", "gwgned.gwe.go.kr", "1426", "0606", "gwgned"),
            new Board("동해", "kwthe.gwe.go.kr", "2537", "061001", "kwthe"),
            new Board("태백", "kwtbe.gwe.go.kr", "2241", "0106", "kwtbe"),
            new Board("속초양양", "gwsyed.gwe.go.kr", "2866", "030301", "kwsyed"),
            new Board("삼척", "sce.gwe.go.kr", "1598", "0304", "kwsche"),
            new Board("홍천", "gwhce.gwe.go.kr", "107512", "0404", "gwhce"),     // 2026-03-19 뒤로 새 글 없음 → 기본 건너뜀
            new Board("횡성", "gwhsed.gwe.go.kr", "1643", "030701", "gwhsed"),
            new Board("영월", "gwywed.gwe.go.kr", "1691", "020301", "gwywed"),
            new Board("평창", "gwpce.gwe.go.kr", "1767", "050302", "gwpce"),
            new Board("정선", "gwjsed.gwe.go.kr", "3138", "020701", "gwjsed"),   // 2026-06-24 뒤로 새 글 없음 → 기본 건너뜀
            new Board("철원", "gwcwed.gwe.go.kr", "2331", "061001", "gwcwed"),
            new Board("화천", "gwhced.gwe.go.kr", "1468", "010901", "gwhced"),
            new Board("양구", "gwyged.gwe.go.kr", "2385", "0702", "kwyged"),     // 2025-08-14 뒤로 새 글 없음 → 기본 건너뜀
            new Board("인제", "gwijed.gwe.go.kr", "2084", "010401", "kwije"),
            new Board("고성", "gwgsed.gwe.go.kr", "2170", "040401", "kwksed"));

    /** 도교육청 계약공개 > 물품, 용역, 공사계약 > 공고보기 (RSS 없음, 목록 첫 쪽만) */
    static final String GWE_ORIGIN = "https://www.gwe.go.kr";
    static final String GWE_KEY = "bTIzMDUzMTA3NjczNjY=";
    static final String GWE_LIST = GWE_ORIGIN + "/open/bbs/list.do?key=" + GWE_KEY;
    static final String GWE_HOST = "www.gwe.go.kr";

    static String gweViewUrl(String bbsSn) {
        return GWE_ORIGIN + "/open/bbs/view.do?key=" + GWE_KEY + "&bbsSn=" + bbsSn;
    }

    private GweduBoards() {
    }
}
