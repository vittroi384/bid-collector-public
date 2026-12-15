package kr.aicoschool.bid.company;

import kr.aicoschool.bid.notice.Tags;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 참가 자격 판정. 나라장터 원본(raw)에 수집기가 붙여 둔 면허 제한(_licenseLimits)·참가 가능 지역(_regions)을
 * 회사 정보와 맞춰 본다(G2bCollector 가 BidPublicInfoService02 의 LicenseLimit02·PrtcptPsblRgn02 로 받음).
 *
 * 면허 제한은 그룹(lmtGrpNo)으로 온다. 같은 그룹 안의 면허는 모두 있어야 하고, 그룹 중 하나만 맞으면 된다고 본다
 * (나라장터 공고 화면의 "제한 그룹" 표기 기준. 정확한 규정은 [확인 필요] — 화면에 그룹을 그대로 보여 사람이 확인).
 *
 *   제한 없음 → 표시 없음(null)
 *   지역 제한이 있는데 회사 지역이 없음 → 자격 없음
 *   면허 제한이 있는데 회사 면허를 아직 안 적음 → 면허 확인
 *   그룹 하나라도 다 가짐 → 자격 맞음, 아니면 자격 없음
 */
public final class Eligibility {

    public record Result(String tag, List<String> reasons, List<List<String>> licenseGroups, List<String> regions) {
    }

    public static final List<String> TAGS = List.of(Tags.ELIGIBLE, Tags.INELIGIBLE, Tags.LICENSE_CHECK);

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private Eligibility() {
    }

    public static Result judge(String raw, CompanyProfile company) {
        JsonNode n;
        try {
            n = raw == null || !raw.strip().startsWith("{") ? null : JSON.readTree(raw);
        } catch (RuntimeException e) {
            n = null;
        }
        if (n == null) {
            return new Result(null, List.of(), List.of(), List.of());
        }
        Map<String, List<String>> groups = new LinkedHashMap<>();
        for (JsonNode l : n.path("_licenseLimits")) {
            String name = l.path("name").asString("").strip();
            if (!name.isEmpty()) {
                groups.computeIfAbsent(l.path("group").asString("1"), k -> new ArrayList<>()).add(name);
            }
        }
        List<String> regions = new ArrayList<>();
        for (JsonNode r : n.path("_regions")) {
            String s = r.asString("").strip();
            if (!s.isEmpty() && !regions.contains(s)) {
                regions.add(s);
            }
        }
        List<List<String>> licenseGroups = new ArrayList<>(groups.values());
        if (licenseGroups.isEmpty() && regions.isEmpty()) {
            return new Result(null, List.of(), licenseGroups, regions);
        }
        List<String> reasons = new ArrayList<>();
        if (!regions.isEmpty() && !regionOk(regions, company.regions())) {
            reasons.add("참가 가능 지역(" + String.join(", ", regions) + ")에 회사 지역이 없어요");
            return new Result(Tags.INELIGIBLE, reasons, licenseGroups, regions);
        }
        if (licenseGroups.isEmpty()) {
            reasons.add("참가 가능 지역에 맞아요");
            return new Result(Tags.ELIGIBLE, reasons, licenseGroups, regions);
        }
        if (company.licenses().isEmpty()) {
            reasons.add("면허 제한이 있어요. 회사 정보에 면허·업종을 적으면 자동으로 판정해요");
            return new Result(Tags.LICENSE_CHECK, reasons, licenseGroups, regions);
        }
        for (List<String> g : licenseGroups) {
            if (g.stream().allMatch(l -> hasLicense(l, company.licenses()))) {
                reasons.add("가진 면허로 낼 수 있어요: " + String.join(" + ", g));
                return new Result(Tags.ELIGIBLE, reasons, licenseGroups, regions);
            }
        }
        reasons.add("필요한 면허가 없어요");
        return new Result(Tags.INELIGIBLE, reasons, licenseGroups, regions);
    }

    static boolean regionOk(List<String> limits, List<String> ours) {
        for (String l : limits) {
            for (String o : ours) {
                if (!o.isBlank() && norm(l).contains(norm(o))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** "업종명/코드" 면허 하나를 회사 면허 목록이 갖고 있는지. 전체·이름·코드 어느 것으로 적어도 맞춘다. */
    static boolean hasLicense(String limit, List<String> ours) {
        String full = norm(limit);
        int slash = full.lastIndexOf('/');
        String name = slash < 0 ? full : full.substring(0, slash);
        String code = slash < 0 ? null : full.substring(slash + 1);
        for (String o : ours) {
            String x = norm(o);
            if (x.isEmpty()) {
                continue;
            }
            int s = x.lastIndexOf('/');
            String xName = s < 0 ? x : x.substring(0, s);
            String xCode = s < 0 ? null : x.substring(s + 1);
            if (x.equals(full) || x.equals(name) || x.equals(code) || xName.equals(name) || (xCode != null && xCode.equals(code))) {
                return true;
            }
        }
        return false;
    }

    private static String norm(String s) {
        return s == null ? "" : s.replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
    }
}
