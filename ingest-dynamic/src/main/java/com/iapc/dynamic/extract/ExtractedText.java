package com.iapc.dynamic.extract;

/** Clean text of a web page or a markdown file, plus its title. */
public record ExtractedText(String title, String text) {
}
