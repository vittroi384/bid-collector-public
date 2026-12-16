package kr.aicoschool.bid.ai;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import tools.jackson.databind.json.JsonMapper;

/**
 * 한글 문서 도구. resources/tools/hwptool.py(python-hwpx)를 프로세스로 부른다(OCR 과 같은 방식).
 * - bid.hwp.python(BID_HWP_PYTHON, 기본 python3). 파이썬이나 python-hwpx 가 없으면 조용히 꺼진다(로그 한 번).
 * - 꺼져 있으면 .hwp 는 못 읽고 서식 초안도 못 만든다. hwpx·PDF 공고문 읽기는 자바(Hwpx·Pdf)로 그대로 된다.
 * - 한 번에 120초까지.
 */
@Component
public class HwpTool {

    private static final Logger log = LoggerFactory.getLogger(HwpTool.class);
    private static final long TIMEOUT_SECONDS = 120;

    /** 표 칸 하나(합친 칸은 첫 칸만). */
    public record Cell(int row, int col, int rowSpan, int colSpan, String text) {
    }

    public record Table(int index, String title, Integer rows, Integer cols, List<Cell> cells) {
    }

    public record Doc(String text, boolean truncated, List<Table> tables) {
    }

    public record Fill(int table, int row, int col, String value) {
    }

    public record FillResult(int filled, List<Map<String, Object>> skipped) {
    }

    public record Section(String heading, List<String> paragraphs) {
    }

    public record Draft(String title, List<Section> sections) {
    }

    private final String python;
    private final JsonMapper json = JsonMapper.builder().build();
    private Boolean available;
    private Path script;

    public HwpTool(@Value("${bid.hwp.python:python3}") String python) {
        this.python = python == null || python.isBlank() ? "python3" : python.strip();
    }

    /** 처음 한 번 "python -c import hwpx" 로 확인한다. */
    public synchronized boolean available() {
        if (available == null) {
            try {
                Process p = new ProcessBuilder(python, "-I", "-c", "import hwpx").redirectErrorStream(true)
                        .redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
                available = p.waitFor(20, TimeUnit.SECONDS) && p.exitValue() == 0;
                if (!available) {
                    p.destroyForcibly();
                }
            } catch (IOException e) {
                available = false;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
            if (!available) {
                log.warn("한글 문서 도구 끔: {} 로 python-hwpx 를 찾지 못함. .hwp 읽기·서식 초안은 안 된다", python);
            }
        }
        return available;
    }

    /** 문서(.hwp·.hwpx 바이트) → 글·표. 못 읽으면 null. */
    public Doc read(byte[] file, String ext) {
        if (file == null || file.length == 0 || !available()) {
            return null;
        }
        Path dir = null;
        try {
            dir = Files.createTempDirectory("bid-hwp");
            Path in = dir.resolve("in." + ("hwp".equalsIgnoreCase(ext) ? "hwp" : "hwpx"));
            Files.write(in, file);
            String res = run(List.of("read", in.toString()));
            return res == null ? null : json.readValue(res, Doc.class);
        } catch (IOException | RuntimeException e) {
            log.warn("한글 문서 읽기 실패: {}", e.toString());
            return null;
        } finally {
            clean(dir);
        }
    }

    /** 서식(.hwp·.hwpx)의 표 칸에 값만 넣어 .hwpx 로. 실패하면 null. */
    public byte[] fill(byte[] form, String ext, List<Fill> values, FillResult[] report) {
        if (form == null || !available()) {
            return null;
        }
        Path dir = null;
        try {
            dir = Files.createTempDirectory("bid-hwp");
            Path in = dir.resolve("in." + ("hwp".equalsIgnoreCase(ext) ? "hwp" : "hwpx"));
            Path out = dir.resolve("out.hwpx");
            Path vals = dir.resolve("values.json");
            Files.write(in, form);
            Files.writeString(vals, json.writeValueAsString(values), StandardCharsets.UTF_8);
            String res = run(List.of("fill", in.toString(), out.toString(), vals.toString()));
            if (res == null || !Files.exists(out)) {
                return null;
            }
            if (report != null && report.length > 0) {
                report[0] = json.readValue(res, FillResult.class);
            }
            return Files.readAllBytes(out);
        } catch (IOException | RuntimeException e) {
            log.warn("서식 채우기 실패: {}", e.toString());
            return null;
        } finally {
            clean(dir);
        }
    }

    /** 새 .hwpx(제목·절·문단). 실패하면 null. */
    public byte[] create(Draft draft) {
        if (draft == null || !available()) {
            return null;
        }
        Path dir = null;
        try {
            dir = Files.createTempDirectory("bid-hwp");
            Path out = dir.resolve("out.hwpx");
            Path d = dir.resolve("draft.json");
            Files.writeString(d, json.writeValueAsString(draft), StandardCharsets.UTF_8);
            String res = run(List.of("new", out.toString(), d.toString()));
            return res == null || !Files.exists(out) ? null : Files.readAllBytes(out);
        } catch (IOException | RuntimeException e) {
            log.warn("새 한글 문서 만들기 실패: {}", e.toString());
            return null;
        } finally {
            clean(dir);
        }
    }

    /** 성공하면 표준 출력(JSON), 실패하면 null. */
    private String run(List<String> args) throws IOException {
        List<String> cmd = new ArrayList<>(List.of(python, "-I", "-X", "utf8", script().toString()));
        cmd.addAll(args);
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.environment().put("PYTHONIOENCODING", "utf-8");
        pb.redirectError(ProcessBuilder.Redirect.DISCARD);
        Process p = pb.start();
        byte[] stdout;
        try (InputStream is = p.getInputStream()) {
            stdout = is.readAllBytes();
            if (!p.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                log.warn("한글 문서 도구 시간 초과: {}", args.getFirst());
                return null;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            p.destroyForcibly();
            return null;
        }
        String s = new String(stdout, StandardCharsets.UTF_8);
        if (p.exitValue() != 0) {
            log.warn("한글 문서 도구 실패({}): {}", args.getFirst(), s.length() > 300 ? s.substring(0, 300) : s);
            return null;
        }
        return s;
    }

    /** jar 안의 스크립트를 임시 파일로 한 번 꺼낸다. */
    private synchronized Path script() throws IOException {
        if (script == null || !Files.exists(script)) {
            try (InputStream is = HwpTool.class.getResourceAsStream("/tools/hwptool.py")) {
                if (is == null) {
                    throw new IOException("tools/hwptool.py 가 없음");
                }
                Path f = Files.createTempFile("bid-hwptool", ".py");
                Files.write(f, is.readAllBytes());
                f.toFile().deleteOnExit();
                script = f;
            }
        }
        return script;
    }

    private static void clean(Path dir) {
        if (dir == null) {
            return;
        }
        try (var files = Files.list(dir)) {
            for (Path f : files.toList()) {
                Files.deleteIfExists(f);
            }
            Files.deleteIfExists(dir);
        } catch (IOException ignored) {
            // 임시 파일 지우기 실패는 결과와 상관없음
        }
    }
}
