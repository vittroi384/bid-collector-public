package kr.aicoschool.bid.collect.detail;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 그림 속 글자 읽기(OCR). Tesseract 명령을 프로세스로 부른다(JNI 안 씀).
 * - bid.ocr.command(BID_OCR_COMMAND, 기본 "tesseract"), bid.ocr.tessdata(BID_OCR_TESSDATA, 비우면 Tesseract 기본 위치), 언어 kor+eng.
 * - 명령이 없거나 안 돌면 OCR 은 조용히 꺼진다(로그 한 번). 수집은 그대로 한다.
 * - 그림 하나에 60초까지. 실패하면 null.
 * - OCR 로 찾은 마감일은 틀릴 수 있어 "마감 확인 필요" 표시를 붙인다(DetailDeadlines).
 */
@Component
public class Ocr {

    private static final Logger log = LoggerFactory.getLogger(Ocr.class);
    private static final long TIMEOUT_SECONDS = 60;

    private final String command;
    private final String tessdata;
    private Boolean available;

    public Ocr(@Value("${bid.ocr.command:tesseract}") String command, @Value("${bid.ocr.tessdata:}") String tessdata) {
        this.command = command == null || command.isBlank() ? "tesseract" : command.strip();
        this.tessdata = tessdata == null || tessdata.isBlank() ? null : tessdata.strip();
    }

    /** 처음 한 번 "tesseract --version" 으로 확인한다. */
    public synchronized boolean available() {
        if (available == null) {
            try {
                Process p = new ProcessBuilder(command, "--version").redirectErrorStream(true)
                        .redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
                available = p.waitFor(10, TimeUnit.SECONDS) && p.exitValue() == 0;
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
                log.warn("OCR 끔: Tesseract 명령을 찾지 못함({}). 그림 속 마감일은 읽지 않는다", command);
            }
        }
        return available;
    }

    /** 그림(png·jpg 등 바이트) → 글. 못 읽으면 null. */
    public String read(byte[] image) {
        if (image == null || image.length == 0 || !available()) {
            return null;
        }
        Path dir = null;
        try {
            dir = Files.createTempDirectory("bid-ocr");
            Path in = dir.resolve("in.img");
            Files.write(in, image);
            List<String> cmd = new ArrayList<>(List.of(command, in.toString(), dir.resolve("out").toString(), "-l", "kor+eng"));
            if (tessdata != null) {
                cmd.add("--tessdata-dir");
                cmd.add(tessdata);
            }
            Process p = new ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            if (!p.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                log.warn("OCR 시간 초과");
                return null;
            }
            Path out = dir.resolve("out.txt");
            return p.exitValue() == 0 && Files.exists(out) ? Files.readString(out, StandardCharsets.UTF_8) : null;
        } catch (IOException e) {
            log.warn("OCR 실패: {}", e.toString());
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } finally {
            if (dir != null) {
                try (var files = Files.list(dir)) {
                    for (Path f : files.toList()) {
                        Files.deleteIfExists(f);
                    }
                    Files.deleteIfExists(dir);
                } catch (IOException ignored) {
                    // 임시 파일 지우기 실패는 수집과 상관없음
                }
            }
        }
    }
}
