package com.wenqu.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * 模型一致性（NFR-08）：领域模型.md 的类图和代码、数据库迁移不一致时失败。规则见 {@link UmlModel}。
 * 第一个测试核对真实的文档；后面几个用一小段假文档证明检查本身能发现问题。
 */
class ModelConsistencyTest {

    private static final Path DOC = Path.of("..", "docs", "领域模型.md");
    private static final Path SOURCES = Path.of("src", "main", "java");
    private static final Path MIGRATIONS = Path.of("src", "main", "resources", "db", "migration");

    @Test
    void classDiagramsMatchTheCode() throws IOException {
        List<UmlModel.Diagram> diagrams = UmlModel.parse(Files.readString(DOC, StandardCharsets.UTF_8));
        assertThat(diagrams).hasSizeGreaterThan(10);
        List<String> problems = UmlModel.check(diagrams, UmlModel.CodeIndex.of(read(SOURCES, ".java")), UmlModel.tables(List.copyOf(read(MIGRATIONS, ".sql").values())));
        assertThat(problems).as("领域模型.md 和代码不一致：\n" + String.join("\n", problems)).isEmpty();
    }

    private static final String SAMPLE = """
            ### 示例

            ```mermaid
            classDiagram
              %% entity: Survey=survey
              %% planned: Quota（DST-10）、Invitee
              %% code: Totals=Flow.Totals, Missing=Flow.Missing
              class Survey {
                +ownerId
                +title
                +publish()
              }
              class SurveyCompiler {
                +compile(survey, options) Result
                +optimize()
              }
              class Quota {
                +tryConsume() Boolean
              }
              class Invitee
              class Ghost
              class Totals {
                +sum()
              }
              class Missing
              SurveyCompiler ..> Survey
            ```
            """;

    private static final UmlModel.CodeIndex CODE = UmlModel.CodeIndex.of(Map.of(
            "SurveyCompiler.java", "public final class SurveyCompiler { public Result compile(SurveyDefinition s, CompileOptions o) { return null; } }",
            "Invitee.java", "record Invitee(String token) {}",
            "Flow.java", "final class Flow { record Totals(int started) { int sum() { return started; } } }",
            "Other.java", "final class Other { record Missing() {} }"));

    private static final Map<String, Set<String>> TABLES = UmlModel.tables(List.of("""
            CREATE TABLE survey (
                id       BIGINT NOT NULL,
                owner_id BIGINT NOT NULL,
                PRIMARY KEY (id)
            ) ENGINE = InnoDB;
            ALTER TABLE survey ADD COLUMN kind VARCHAR(32) NULL;
            """));

    @Test
    void parserReadsClassesMembersAndMarks() {
        List<UmlModel.Diagram> diagrams = UmlModel.parse(SAMPLE);
        assertThat(diagrams).hasSize(1);
        UmlModel.Diagram diagram = diagrams.get(0);
        assertThat(diagram.section()).isEqualTo("示例");
        assertThat(diagram.planned()).containsExactly("Quota", "Invitee");
        assertThat(diagram.entities()).containsEntry("Survey", "survey");
        assertThat(diagram.aliases()).containsEntry("Totals", "Flow.Totals");
        assertThat(diagram.classes()).extracting(UmlModel.UmlClass::name)
                .containsExactly("Survey", "SurveyCompiler", "Quota", "Invitee", "Ghost", "Totals", "Missing");
        assertThat(diagram.classes().get(1).methods()).containsExactly("compile", "optimize");
        assertThat(diagram.classes().get(0).attributes()).containsExactly("ownerId", "title");
        assertThat(TABLES.get("survey")).containsExactlyInAnyOrder("id", "owner_id", "kind");
    }

    @Test
    void checkerFindsEveryKindOfDrift() {
        List<String> problems = UmlModel.check(UmlModel.parse(SAMPLE), CODE, TABLES);
        assertThat(problems).hasSize(5);
        // 嵌套类的映射：Totals 在 Flow 里，通过；Missing 不在 Flow 里，报错
        assertThat(problems).anyMatch(problem -> problem.contains("Missing：代码里没有 Flow.Missing"));
        assertThat(problems).noneMatch(problem -> problem.contains("Totals"));
        // 实体的属性对不上列
        assertThat(problems).anyMatch(problem -> problem.contains("Survey：表 survey 没有列 title"));
        // 方法不存在
        assertThat(problems).anyMatch(problem -> problem.contains("SurveyCompiler：代码里找不到方法 optimize()"));
        // 标了 planned 却已经实现
        assertThat(problems).anyMatch(problem -> problem.contains("Invitee：代码里已经有这个类，去掉 planned 标记"));
        // 既不在代码里也没有标记
        assertThat(problems).anyMatch(problem -> problem.contains("Ghost：代码里没有这个类"));
        // 实体上的操作（publish）不核对；planned 且没实现的 Quota 不报
        assertThat(problems).noneMatch(problem -> problem.contains("publish") || problem.contains("Quota"));
    }

    @Test
    void camelCaseMapsToColumns() {
        assertThat(UmlModel.snake("ownerId")).isEqualTo("owner_id");
        assertThat(UmlModel.snake("publishedVersionId")).isEqualTo("published_version_id");
        assertThat(UmlModel.snake("SurveyVersion")).isEqualTo("survey_version");
    }

    private static Map<String, String> read(Path root, String extension) {
        Map<String, String> files = new LinkedHashMap<>();
        try (Stream<Path> paths = Files.walk(root)) {
            for (Path path : new ArrayList<>(paths.filter(file -> file.toString().endsWith(extension)).toList())) {
                files.put(path.toString(), Files.readString(path, StandardCharsets.UTF_8));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return files;
    }
}
