package com.viscosiety.viscorunner;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

/** The ROOT landing page shows a card per component it can see in components.json. */
class LandingPageTest {

    private static final Path PAGE = Path.of("src/webapp/ROOT/index.html");
    private static final Path LOADER = Path.of("src/webapp/ROOT/brand-loader.js");
    private static final Path RUNTIME_LOADER = Path.of("../viscolink/src/main/webapp/brand-loader.js");

    /** The console's card asks the brand for the key "control"; "forge" is only what an older brand.json calls it. */
    @Test
    void theConsoleCardAsksTheBrandForTheKeyControl() throws Exception {
        String html = Files.readString(PAGE);
        assertTrue(html.contains("data-brand-name=\"control\""), "the card's name comes from the brand key control");
        assertFalse(html.contains("data-brand-name=\"forge\""), "no element asks for the old key");
    }

    /** A brand.json written before the rename has only "forge": the loader falls back to it, for names and for the title. */
    @Test
    void theBrandLoaderReadsTheOldKeyWhenTheNewOneIsAbsent() throws Exception {
        String js = Files.readString(LOADER);
        assertTrue(js.contains("LEGACY_KEYS = { control: 'forge' }"), "control falls back to forge");
        assertTrue(js.contains("value = names[LEGACY_KEYS[key]];"), "the fallback is read only through the table");
        // A key without an older name (link, store, suite, company) must not be looked up as names[undefined].
        int guard = js.indexOf("if (!Object.prototype.hasOwnProperty.call(LEGACY_KEYS, key)) return null;");
        assertTrue(guard >= 0 && guard < js.indexOf("names[LEGACY_KEYS[key]]"), "the table is asked only for a key it holds");
        assertFalse(js.contains("names[el.getAttribute('data-brand-name')]"), "no lookup bypasses the fallback");
        assertFalse(js.contains("names[titleKey]"), "the title goes through the same lookup");
    }

    /** One loader, served by two webapps: the copies must not drift. */
    @Test
    void bothCopiesOfTheBrandLoaderAreTheSameFile() throws Exception {
        assertArrayEquals(Files.readAllBytes(LOADER), Files.readAllBytes(RUNTIME_LOADER));
    }

    @Test
    void theConsoleCardExistsHiddenAndIsShownForTheConsoleComponent() throws Exception {
        String html = Files.readString(PAGE);
        assertTrue(html.contains("id=\"card-console\""), "a card for the ViscoControl console");
        assertTrue(html.contains("href=\"/console/ui/\""), "it opens the console UI");
        assertTrue(html.matches("(?s).*<a class=\"card\" id=\"card-console\" href=\"/console/ui/\" hidden>.*"), "hidden until components.json names it");
        assertTrue(html.contains("comp.id === 'console'"), "components.json's console entry unhides it");
    }
}
