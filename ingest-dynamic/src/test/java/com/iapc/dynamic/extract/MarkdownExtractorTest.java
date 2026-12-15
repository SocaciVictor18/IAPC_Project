package com.iapc.dynamic.extract;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MarkdownExtractorTest {

    @Test
    void markdownBecomesPlainText() {
        String md = """
                [![Build](https://img.shields.io/badge/build-passing-green.svg)](https://ci.example.com)
                <!-- hidden comment -->
                # Handbook

                Read the **setup** guide in [the docs](https://example.com/docs) and run `make`.

                ```bash
                make install
                ```

                | Option | Default |
                |--------|---------|
                | size   | 300     |

                [docs]: https://example.com/docs
                """;

        ExtractedText text = MarkdownExtractor.extract(md, "README.md");

        assertThat(text.title()).isEqualTo("Handbook");
        assertThat(text.text()).isEqualTo("""
                # Handbook

                Read the setup guide in the docs and run make.

                make install

                Option | Default
                size | 300""");
    }

    @Test
    void unclosedCommentDoesNotHang() {
        String md = "# Title\ntext <!-- " + "x".repeat(200_000);

        assertThat(MarkdownExtractor.extract(md, "f").text()).isEqualTo("# Title\ntext");
    }
}
