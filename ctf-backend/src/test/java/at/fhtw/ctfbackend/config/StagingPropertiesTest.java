package at.fhtw.ctfbackend.config;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class StagingPropertiesTest {

    private static final String TOKEN =
        "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
    private static final String ORIGIN = "https://ctf.example";

    @Test
    void enabledWithValidTokenAndOrigin() {
        StagingProperties properties = new StagingProperties(TOKEN, ORIGIN, null);

        assertTrue(properties.isEnabled());
        assertEquals(TOKEN, properties.getControlToken());
        assertEquals(ORIGIN, properties.getControlOrigin());
        assertTrue(properties.isOriginAllowed(ORIGIN));
        assertEquals(StagingProperties.DEFAULT_PUBLIC_URL, properties.getPublicUrl());
    }

    @Test
    void originMatchingIsExact() {
        StagingProperties properties = new StagingProperties(TOKEN, ORIGIN, null);

        assertFalse(properties.isOriginAllowed(null));
        assertFalse(properties.isOriginAllowed("https://ctf.example.evil"));
        assertFalse(properties.isOriginAllowed("http://ctf.example"));
        assertFalse(properties.isOriginAllowed("https://ctf.example:443"));
        assertFalse(properties.isOriginAllowed(" https://ctf.example"));
    }

    @Test
    void trailingSlashIsNormalizedButPathIsRejected() {
        StagingProperties trailingSlash = new StagingProperties(
            TOKEN,
            "https://CTF.Example/",
            null
        );
        assertTrue(trailingSlash.isEnabled());
        assertTrue(trailingSlash.isOriginAllowed("https://ctf.example"));

        StagingProperties withPath = new StagingProperties(
            TOKEN,
            "https://ctf.example/admin",
            null
        );
        assertFalse(withPath.isEnabled());
    }

    @Test
    void invalidTokenDisablesControls() {
        assertFalse(new StagingProperties("", ORIGIN, null).isEnabled());
        assertFalse(new StagingProperties(null, ORIGIN, null).isEnabled());
        assertFalse(new StagingProperties("a".repeat(63), ORIGIN, null).isEnabled());
        assertFalse(new StagingProperties("z".repeat(64), ORIGIN, null).isEnabled());
    }

    @Test
    void invalidOriginDisablesControls() {
        assertFalse(new StagingProperties(TOKEN, "", null).isEnabled());
        assertFalse(new StagingProperties(TOKEN, null, null).isEnabled());
        assertFalse(new StagingProperties(TOKEN, "ftp://ctf.example", null).isEnabled());
        assertFalse(
            new StagingProperties(TOKEN, "https://user@ctf.example", null).isEnabled()
        );
        assertFalse(
            new StagingProperties(TOKEN, "https://ctf.example?a=1", null).isEnabled()
        );
    }

    @Test
    void publicUrlIsValidatedAndNormalized() {
        StagingProperties normalized = new StagingProperties(
            TOKEN,
            ORIGIN,
            "https://staging.example/base/"
        );
        assertEquals("https://staging.example/base", normalized.getPublicUrl());

        StagingProperties invalid = new StagingProperties(
            TOKEN,
            ORIGIN,
            "javascript:alert(1)"
        );
        assertNull(invalid.getPublicUrl());
    }
}
