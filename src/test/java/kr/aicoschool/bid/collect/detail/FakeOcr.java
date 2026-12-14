package kr.aicoschool.bid.collect.detail;

import java.util.ArrayList;
import java.util.List;

/** 테스트용 OCR: Tesseract 없이 정해 둔 글(실제 OCR 결과를 저장해 둔 것)을 돌려준다. 몇 번 불렸는지 센다. */
public class FakeOcr extends Ocr {

    private final List<String> answers;
    public final List<byte[]> seen = new ArrayList<>();

    public FakeOcr(String... answers) {
        super("시험용", "");
        this.answers = List.of(answers);
    }

    @Override
    public synchronized boolean available() {
        return true;
    }

    @Override
    public String read(byte[] image) {
        seen.add(image);
        return seen.size() <= answers.size() ? answers.get(seen.size() - 1) : null;
    }
}
