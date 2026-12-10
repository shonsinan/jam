package io.jam.knowledge.parser;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;

import java.io.IOException;
import java.nio.file.Path;

/**
 * PDF parser backed by Apache PDFBox. Registered only when pdfbox is on the classpath
 * (optional dependency).
 */
public class PdfParser implements DocumentParser {

    @Override
    public String extension() {
        return "pdf";
    }

    @Override
    public String extract(Path file) throws IOException {
        try (PDDocument document = Loader.loadPDF(file.toFile())) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            return stripper.getText(document);
        }
    }
}
