package kr.aicoschool.bid.collect.gwd;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;

import javax.imageio.ImageIO;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * 강원도청 PDF 첨부: 글 층이 있으면 글을, 없으면(스캔본) 앞 몇 쪽을 그림으로 그려 OCR 에 넘긴다(PDFBox).
 * 크기 한도를 넘거나 못 읽으면 null·빈 목록.
 */
public final class Pdf {

    static final int MAX_FILE = 10 * 1024 * 1024;
    static final int OCR_PAGES = 3;
    private static final float DPI = 200;

    private Pdf() {
    }

    /** 글 층의 글. 글 층이 없거나(공백뿐) 못 읽으면 null. */
    public static String text(byte[] file) {
        if (file == null || file.length == 0 || file.length > MAX_FILE) {
            return null;
        }
        try (PDDocument doc = Loader.loadPDF(file)) {
            String text = new PDFTextStripper().getText(doc);
            return text == null || text.isBlank() ? null : text;
        } catch (IOException e) {
            return null;
        }
    }

    /** 앞 OCR_PAGES 쪽을 PNG 로. */
    static List<byte[]> pageImages(byte[] file) {
        List<byte[]> out = new ArrayList<>();
        if (file == null || file.length == 0 || file.length > MAX_FILE) {
            return out;
        }
        try (PDDocument doc = Loader.loadPDF(file)) {
            PDFRenderer renderer = new PDFRenderer(doc);
            for (int i = 0; i < Math.min(OCR_PAGES, doc.getNumberOfPages()); i++) {
                var png = new ByteArrayOutputStream();
                ImageIO.write(renderer.renderImageWithDPI(i, DPI, ImageType.GRAY), "png", png);
                out.add(png.toByteArray());
            }
        } catch (IOException e) {
            return out;
        }
        return out;
    }
}
