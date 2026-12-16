package kr.aicoschool.bid.collect.gwd;

import org.jsoup.parser.Parser;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 한글 hwpx(zip 안의 XML) → 줄 단위 글. 강원도청 첨부 공고문에서 접수 기간을 찾는 데만 쓴다.
 * - Contents/section0.xml, section1.xml … 을 번호 순서로 읽고, 문단(hp:p) 하나를 한 줄로 만든다.
 *   표 칸도 문단이라 "접수기간" 칸과 날짜 칸은 다음 줄이 된다(DeadlineText 가 머리 줄 아래를 본다).
 * - 내려받은 파일 크기와 풀어낸 크기에 한도를 둔다(이상한 파일이 메모리를 다 쓰지 않게). 넘거나 못 읽으면 null.
 */
public final class Hwpx {

    static final int MAX_FILE = 5 * 1024 * 1024;
    static final int MAX_XML = 20 * 1024 * 1024;
    private static final Pattern SECTION = Pattern.compile("Contents/section(\\d+)\\.xml");
    private static final Pattern PARA_END = Pattern.compile("</hp:p>");
    private static final Pattern TAG = Pattern.compile("<[^>]*>");

    private Hwpx() {
    }

    public static String text(byte[] file) {
        if (file == null || file.length == 0 || file.length > MAX_FILE) {
            return null;
        }
        Map<Integer, String> sections = new TreeMap<>();
        long total = 0;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(file))) {
            ZipEntry e;
            while ((e = zip.getNextEntry()) != null) {
                Matcher m = SECTION.matcher(e.getName());
                if (!m.matches()) {
                    continue;
                }
                byte[] xml = readCapped(zip, MAX_XML - total);
                if (xml == null) {
                    return null;
                }
                total += xml.length;
                sections.put(Integer.parseInt(m.group(1)), new String(xml, StandardCharsets.UTF_8));
            }
        } catch (IOException | IllegalArgumentException e) {
            return null;
        }
        if (sections.isEmpty()) {
            return null;
        }
        StringBuilder out = new StringBuilder();
        for (String xml : sections.values()) {
            String lines = Parser.unescapeEntities(TAG.matcher(PARA_END.matcher(xml).replaceAll("\n")).replaceAll(""), false);
            for (String line : lines.split("\n")) {
                if (!line.isBlank()) {
                    out.append(line.strip()).append('\n');
                }
            }
        }
        return out.toString();
    }

    /** 한도까지만 읽는다. 넘으면 null. */
    private static byte[] readCapped(InputStream in, long limit) throws IOException {
        byte[] data = in.readNBytes((int) Math.max(0, Math.min(Integer.MAX_VALUE - 8, limit + 1)));
        return data.length > limit ? null : data;
    }
}
