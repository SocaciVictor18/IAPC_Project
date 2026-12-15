package com.iapc.dynamic;

import com.iapc.common.pdf.PdfParser;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
@ConfigurationPropertiesScan
public class IngestDynamicApplication {

    public static void main(String[] args) {
        SpringApplication.run(IngestDynamicApplication.class, args);
    }

    @Bean
    PdfParser pdfParser() {
        return new PdfParser();
    }
}
