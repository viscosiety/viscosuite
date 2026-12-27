package com.viscosiety.viscorunner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * The old URL prefixes are kept for good: links, bookmarks and callers of an instance made before the
 * rename keep working whatever the products are called. This test holds the /viscoforge rules as text;
 * {@link RuntimeSessionCookieScopeTest} runs the rules in a real Tomcat.
 */
class RewriteAliasesTest {

    private static final Path RULES = Path.of("conf/Catalina/localhost/rewrite.config");

    @Test
    void theFourViscoforgeRulesStandAsTheyAre() throws IOException {
        List<String> lines = Files.readAllLines(RULES);
        List<String> expected = List.of(
            "RewriteCond %{REQUEST_METHOD} ^GET$",
            "RewriteCond %{HTTP:Accept} text/html",
            "RewriteRule ^/viscoforge/(.*)$ /console/$1 [R=302,L]",
            "RewriteCond %{REQUEST_METHOD} ^GET$",
            "RewriteCond %{HTTP:Accept} text/html",
            "RewriteRule ^/viscoforge$ /console/ [R=302,L]",
            "RewriteRule ^/viscoforge$ /console/ [L]",
            "RewriteRule ^/viscoforge/(.*)$ /console/$1 [L]");
        int first = lines.indexOf("RewriteRule ^/viscoforge/(.*)$ /console/$1 [R=302,L]");
        assertTrue(first >= 2, "rewrite.config redirects a browser from /viscoforge/... to /console/...");
        assertEquals(expected, lines.subList(first - 2, first - 2 + expected.size()),
            "the browser redirect (two rules, each for GET of text/html) and the in-place rewrite (two rules)");
        assertEquals(4, lines.stream().filter(l -> l.startsWith("RewriteRule ^/viscoforge")).count(),
            "exactly four /viscoforge rules");
    }

    /** No alias for the new product name: the console lives at /console, which names no product. */
    @Test
    void noRuleNamesTheNewProduct() throws IOException {
        assertFalse(Files.readString(RULES).toLowerCase().contains("viscocontrol"));
    }

    /** A comment line makes Tomcat's RewriteValve drop the conditions that follow it. */
    @Test
    void theFileHasNoCommentOrBlankLine() throws IOException {
        for (String line : Files.readAllLines(RULES)) {
            assertFalse(line.isBlank(), "no blank line");
            assertFalse(line.stripLeading().startsWith("#"), "no comment line: " + line);
            assertTrue(line.startsWith("RewriteCond ") || line.startsWith("RewriteRule "), "a rule or a condition: " + line);
        }
    }
}
