package io.jam.knowledge.parser;

import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Office parser backed by Apache POI: docx (paragraphs + tables) and xlsx (rows joined
 * as tab-separated lines). Registered only when poi-ooxml is on the classpath
 * (optional dependency).
 */
public class OfficeParser implements DocumentParser {

    @Override
    public String extension() {
        return "docx";
    }

    @Override
    public String extract(Path file) throws IOException {
        String name = file.getFileName().toString().toLowerCase();
        if (name.endsWith(".xlsx")) {
            return extractXlsx(file);
        }
        return extractDocx(file);
    }

    private String extractDocx(Path file) throws IOException {
        StringBuilder text = new StringBuilder();
        try (InputStream in = Files.newInputStream(file);
                XWPFDocument doc = new XWPFDocument(in)) {
            for (XWPFParagraph paragraph : doc.getParagraphs()) {
                String line = paragraph.getText();
                if (line != null && !line.isBlank()) {
                    text.append(line).append('\n');
                }
            }
            for (XWPFTable table : doc.getTables()) {
                for (XWPFTableRow row : table.getRows()) {
                    StringBuilder line = new StringBuilder();
                    row.getTableCells().forEach(cell -> {
                        if (line.length() > 0) {
                            line.append(" | ");
                        }
                        line.append(cell.getText().trim());
                    });
                    if (line.length() > 0) {
                        text.append(line).append('\n');
                    }
                }
            }
        }
        return text.toString();
    }

    private String extractXlsx(Path file) throws IOException {
        StringBuilder text = new StringBuilder();
        try (InputStream in = Files.newInputStream(file);
                XSSFWorkbook workbook = new XSSFWorkbook(in)) {
            for (int s = 0; s < workbook.getNumberOfSheets(); s++) {
                XSSFSheet sheet = workbook.getSheetAt(s);
                text.append("# sheet: ").append(sheet.getSheetName()).append('\n');
                sheet.forEach(row -> {
                    StringBuilder line = new StringBuilder();
                    row.forEach(cell -> {
                        if (line.length() > 0) {
                            line.append(" | ");
                        }
                        line.append(cell.toString().trim());
                    });
                    if (line.length() > 0) {
                        text.append(line).append('\n');
                    }
                });
            }
        }
        return text.toString();
    }
}
