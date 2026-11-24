package com.wenqu.core;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 用测试守住两条项目规则，避免只写在文档里。（覆盖功能：NFR-04 可测试） */
class ProjectRulesTest {

    @Test
    void corePackageDoesNotDependOnFrameworks() throws IOException {
        try (Stream<Path> files = Files.walk(Path.of("src", "main", "java", "com", "wenqu", "core"))) {
            List<Path> offenders = files.filter(path -> path.toString().endsWith(".java"))
                    .filter(ProjectRulesTest::importsFramework)
                    .toList();
            assertThat(offenders).isEmpty();
        }
    }

    @Test
    void restrictedScalesStayOutOfThePublicFolder() throws IOException {
        Path folder = Path.of("..", "data", "scales", "public");
        JsonMapper json = JsonMapper.builder().build();
        try (Stream<Path> files = Files.list(folder)) {
            for (Path path : files.filter(item -> item.toString().endsWith(".json")).toList()) {
                JsonNode license = json.readTree(Files.readString(path, StandardCharsets.UTF_8)).path("license");
                assertThat(license.path("publicRepoAllowed").asBoolean(false))
                        .as("%s 不能放在 public 目录", path.getFileName())
                        .isTrue();
            }
        }
    }

    private static boolean importsFramework(Path path) {
        try {
            String source = Files.readString(path, StandardCharsets.UTF_8);
            return source.contains("import org.springframework") || source.contains("import com.baomidou");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
