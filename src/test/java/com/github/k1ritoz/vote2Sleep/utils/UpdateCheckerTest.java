package com.github.k1ritoz.vote2Sleep.utils;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class UpdateCheckerTest {

    @Test
    void comparesSemanticVersionsAccurately() {
        assertTrue(UpdateChecker.isNewerVersion("1.3.0", "1.4.0"));
        assertTrue(UpdateChecker.isNewerVersion("1.3", "1.3.1"));
        assertTrue(UpdateChecker.isNewerVersion("1.9.9", "2.0.0"));
        assertTrue(UpdateChecker.isNewerVersion("1.3.0-SNAPSHOT", "1.4.0"));
        assertFalse(UpdateChecker.isNewerVersion("1.3.0", "1.3"));
        assertFalse(UpdateChecker.isNewerVersion("1.4.0", "1.3.9"));
        assertFalse(UpdateChecker.isNewerVersion("1.4.0", "v1.4.0"));
    }

    @Test
    void extractsHighestStableReleaseFromModrinthJsonWithNestedObjects() {
        String sampleJson = """
                [
                  {
                    "version_number": "1.5.0-beta.1",
                    "version_type": "beta",
                    "files": [{"id": "abc", "hashes": {"sha1": "123"}}]
                  },
                  {
                    "version_number": "1.3.0",
                    "version_type": "release",
                    "files": [{"id": "def", "hashes": {"sha1": "456"}}]
                  },
                  {
                    "version_number": "1.4.0",
                    "version_type": "release",
                    "files": [{"id": "ghi", "hashes": {"sha1": "789"}}],
                    "dependencies": [{"project_id": "xyz"}]
                  }
                ]
                """;

        assertEquals("1.4.0", UpdateChecker.extractLatestModrinthVersion(sampleJson));
        assertNull(UpdateChecker.extractLatestModrinthVersion("[]"));
        assertNull(UpdateChecker.extractLatestModrinthVersion(""));
    }
}
