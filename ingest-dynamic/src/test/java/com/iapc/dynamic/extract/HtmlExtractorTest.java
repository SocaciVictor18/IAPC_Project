package com.iapc.dynamic.extract;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

public class HtmlExtractorTest {

    public static final String PAGE = """
            <html><head><title>Password policy</title><script>track()</script><style>p{}</style></head>
            <body>
              <header class="site-header"><a href="/">Home</a> | <a href="/about">About us</a></header>
              <nav><ul><li>Products</li><li>Pricing</li></ul></nav>
              <div id="cookie-consent">We use cookies. <button>Accept all cookies</button></div>
              <main>
                <div class="navheader">Prev | Up | Next</div>
                <h1>Password policy <a class="anchor" href="#top">#</a></h1>
                <p>Passwords have at least 14 characters.</p>
                <h2>Multi factor login</h2>
                <ul><li>Email</li><li>VPN</li></ul>
                <table><tr><th>System</th><th>MFA</th></tr><tr><td>Payroll</td><td>Required</td></tr></table>
                <div class="share-buttons">Share on Twitter</div>
              </main>
              <aside class="sidebar">Related posts</aside>
              <footer>© 2026 Example Corp. All rights reserved.</footer>
            </body></html>
            """;

    @Test
    void boilerplateIsRemoved() {
        String text = HtmlExtractor.extract(PAGE, "https://example.com/policy").text();

        assertThat(text).doesNotContain("Home", "About us", "Products", "cookies", "Twitter", "Related posts",
                "All rights reserved", "track()", "Prev | Up", "policy #");
    }

    @Test
    void contentKeepsItsStructure() {
        ExtractedText page = HtmlExtractor.extract(PAGE, "https://example.com/policy");

        assertThat(page.title()).isEqualTo("Password policy");
        assertThat(page.text()).contains("# Password policy", "Passwords have at least 14 characters.",
                "## Multi factor login", "- Email\n- VPN", "System | MFA\nPayroll | Required");
    }

    @Test
    void pageWithoutMainUsesTheBody() {
        String text = HtmlExtractor.extract("<html><body><nav>Menu</nav><p>Only text.</p></body></html>", "u").text();

        assertThat(text).isEqualTo("Only text.");
    }
}
