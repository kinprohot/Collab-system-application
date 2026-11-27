package com.collab.common.crypto;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class Sha256UtilTest {

    @Test
    void sha256FileAndHex_matchStandardVector(@TempDir Path tempDir) throws Exception {
        String expected = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";
        assertThat(Sha256Util.sha256Hex("abc")).isEqualTo(expected);

        Path f = tempDir.resolve("sample.txt");
        Files.writeString(f, "abc");
        assertThat(Sha256Util.sha256File(f)).isEqualTo(expected);
        assertThat(Sha256Util.constantTimeEquals(expected, expected)).isTrue();
        assertThat(Sha256Util.constantTimeEquals(expected, "wrong")).isFalse();
        assertThat(Sha256Util.constantTimeEquals(null, expected)).isFalse();
    }
}
