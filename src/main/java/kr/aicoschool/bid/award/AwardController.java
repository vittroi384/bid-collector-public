package kr.aicoschool.bid.award;

import kr.aicoschool.bid.web.ApiError;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 낙찰 결과. 기관 페이지(작업자 B)도 쓴다:
 * GET /api/awards?org=기관명&limit=N → [{bidNtceNo, title, organization, winner, amount, rate, bidders, openedAt, ...}]
 */
@RestController
@RequestMapping("/api/awards")
public class AwardController {

    private final AwardStore store;

    public AwardController(AwardStore store) {
        this.store = store;
    }

    @GetMapping
    public List<AwardStore.View> list(@RequestParam(required = false) String org,
                                      @RequestParam(required = false) String winner,
                                      @RequestParam(required = false) String q,
                                      @RequestParam(defaultValue = "0") int page,
                                      @RequestParam(defaultValue = "30") int limit) {
        if (page < 0 || limit < 1 || limit > 100) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "쪽 번호나 개수를 다시 확인해 주세요");
        }
        return store.search(org, winner, q, page, limit);
    }

    @GetMapping("/stats")
    public AwardStore.Stats stats(@RequestParam(required = false) String org) {
        return store.stats(org);
    }
}
