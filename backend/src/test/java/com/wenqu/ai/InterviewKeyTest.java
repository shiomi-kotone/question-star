package com.wenqu.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** AI-12：签名密钥重启后沿用，不合格的配置不会让后端起不来。 */
class InterviewKeyTest {

    @TempDir
    Path dir;

    @Test
    void configuredKeyWins() throws Exception {
        byte[] configured = new byte[20];
        configured[0] = 7;
        Path file = dir.resolve("interview.key");
        assertThat(InterviewKey.resolve(Base64.getEncoder().encodeToString(configured), file.toString())).isEqualTo(configured);
        assertThat(file).doesNotExist();
    }

    @Test
    void generatedFileIsReusedAfterRestart() throws Exception {
        Path file = dir.resolve("nested").resolve("interview.key");
        byte[] first = InterviewKey.resolve("", file.toString());
        assertThat(file).exists();
        assertThat(Base64.getDecoder().decode(Files.readString(file, StandardCharsets.US_ASCII).trim())).isEqualTo(first);
        assertThat(InterviewKey.resolve(null, file.toString())).isEqualTo(first);
    }

    @Test
    void badConfiguredKeyFallsBackToFile() throws Exception {
        Path file = dir.resolve("interview.key");
        byte[] fromFile = InterviewKey.resolve("", file.toString());
        assertThat(InterviewKey.resolve("not base64!", file.toString())).isEqualTo(fromFile);
        assertThat(InterviewKey.resolve(Base64.getEncoder().encodeToString(new byte[8]), file.toString())).isEqualTo(fromFile);
    }

    @Test
    void badFileIsLeftAloneAndAnInMemoryKeyIsUsed() throws Exception {
        Path file = dir.resolve("interview.key");
        Files.writeString(file, "short", StandardCharsets.US_ASCII);
        byte[] first = InterviewKey.resolve("", file.toString());
        byte[] second = InterviewKey.resolve("", file.toString());
        assertThat(first).hasSize(32);
        assertThat(second).isNotEqualTo(first);
        assertThat(Files.readString(file, StandardCharsets.US_ASCII)).isEqualTo("short");
    }

    @Test
    void noFileConfiguredUsesAnInMemoryKey() {
        assertThat(InterviewKey.resolve("", "")).hasSize(32);
        assertThat(InterviewKey.resolve("", "")).isNotEqualTo(InterviewKey.resolve("", ""));
    }
}
