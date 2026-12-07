package com.iapc.ingest.pdf;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads a PDF page by page with PDFBox.
 * I use PDFTextStripper in reading order (not the layout reader of Spring AI) because the layout
 * reader puts two columns on the same line and mixes their sentences.
 */
@Component
public class PdfParser {

    public List<PdfPage> parse(byte[] pdf) {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(false); // keep the order of the text in the file = column by column
            List<String> rawPages = new ArrayList<>();
            for (int page = 1; page <= document.getNumberOfPages(); page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                rawPages.add(stripper.getText(document));
            }
            return TextCleaner.clean(rawPages);
        } catch (IOException e) {
            throw new IllegalArgumentException("The file is not a readable PDF: " + e.getMessage(), e);
        }
    }
}
