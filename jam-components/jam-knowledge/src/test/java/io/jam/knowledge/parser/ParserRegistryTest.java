package io.jam.knowledge.parser;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies the parser extension point: plain text always available; pdf/docx/xlsx
 * registered when their libraries are present (they are on the test classpath).
 */
class ParserRegistryTest {

    @TempDir
    Path tempDir;

    private final ParserRegistry registry = new ParserRegistry();

    @Test
    void plainTextFormatsAlwaysSupported() throws Exception {
        Path file = tempDir.resolve("notes.md");
        Files.writeString(file, "# 标题\n\n正文内容", StandardCharsets.UTF_8);

        assertTrue(registry.supports(file));
        assertEquals("# 标题\n\n正文内容", registry.parse(file));
        assertTrue(registry.supportedExtensions().contains("md"));
    }

    @Test
    void unsupportedExtensionRejected() throws Exception {
        Path file = tempDir.resolve("data.bin");
        Files.writeString(file, "binary");

        assertFalse(registry.supports(file));
        assertThrows(java.io.IOException.class, () -> registry.parse(file));
    }

    @Test
    void pdfParsedWhenPdfboxPresent() throws Exception {
        Path pdf = tempDir.resolve("report.pdf");
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(doc, page)) {
                content.beginText();
                content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                content.newLineAtOffset(50, 700);
                content.showText("Inverter overvoltage threshold 950V");
                content.endText();
            }
            doc.save(pdf.toFile());
        }

        assertTrue(registry.supports(pdf), "pdf should be supported with pdfbox on classpath");
        String text = registry.parse(pdf);
        assertTrue(text.contains("950V"), "pdf text should be extracted, got: " + text);
    }

    @Test
    void docxParsedWhenPoiPresent() throws Exception {
        Path docx = tempDir.resolve("manual.docx");
        try (XWPFDocument doc = new XWPFDocument()) {
            doc.createParagraph().createRun().setText("直流过压保护阈值为 950V");
            try (OutputStream out = Files.newOutputStream(docx)) {
                doc.write(out);
            }
        }

        assertTrue(registry.supports(docx), "docx should be supported with poi on classpath");
        String text = registry.parse(docx);
        assertTrue(text.contains("950V"), "docx text should be extracted, got: " + text);
    }

    @Test
    void xlsxParsedWhenPoiPresent() throws Exception {
        Path xlsx = tempDir.resolve("metrics.xlsx");
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            var sheet = workbook.createSheet("指标");
            var row = sheet.createRow(0);
            row.createCell(0).setCellValue("电站");
            row.createCell(1).setCellValue("清河");
            try (OutputStream out = Files.newOutputStream(xlsx)) {
                workbook.write(out);
            }
        }

        assertTrue(registry.supports(xlsx), "xlsx should be supported with poi on classpath");
        String text = registry.parse(xlsx);
        assertTrue(text.contains("清河"), "xlsx cells should be extracted, got: " + text);
    }
}
