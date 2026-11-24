package com.wenqu.core;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.compiler.CompileOptions;
import com.wenqu.core.compiler.SurveyCompiler;
import com.wenqu.core.expr.Evaluator;
import com.wenqu.core.expr.ExprParser;
import com.wenqu.core.expr.ExprTree;
import com.wenqu.core.runtime.SurveyWalker;
import com.wenqu.core.survey.SurveyReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * 跑 protocol/conformance 的共享用例（CHK-09），前端的 conformance.spec.ts 跑同一批。
 * 前端没有解析器，语法树和编译产物由这里写到 generated/ 供前端读取。
 * <p>覆盖功能：NFR-02 一致性、LOG-01 表达式语言、LOG-03 显示逻辑、LOG-04 跳转逻辑、LOG-05 条件结束、LOG-07 计算变量、LOG-12 动态必填和禁用。
 */
class ConformanceTest {

    private static final Path ROOT = Path.of("..", "protocol", "conformance");
    private static final Path GENERATED = ROOT.resolve("generated");
    private static final double EPSILON = 1e-9;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void expressionsFollowTheSpec() throws IOException {
        List<String> failures = new ArrayList<>();
        for (Map<String, Object> testCase : list("expressions.json")) {
            String name = (String) testCase.get("name");
            try {
                Object actual = Evaluator.evaluate(tree((String) testCase.get("source")), map(testCase.get("scope")));
                if (!sameValue(testCase.get("expected"), actual)) {
                    failures.add(name + "：期望 " + testCase.get("expected") + "，实际 " + actual);
                }
            } catch (RuntimeException e) {
                failures.add(name + "：抛出异常 " + e);
            }
        }
        assertThat(failures).isEmpty();
    }

    @Test
    void walksFollowTheSpec() throws IOException {
        Map<String, Map<String, Object>> compiled = new LinkedHashMap<>();
        List<String> failures = new ArrayList<>();
        for (Map<String, Object> testCase : list("walks.json")) {
            String name = (String) testCase.get("name");
            try {
                String survey = (String) testCase.get("survey");
                if (!compiled.containsKey(survey)) {
                    compiled.put(survey, compile(survey));
                }
                SurveyWalker.Result result = SurveyWalker.walk(compiled.get(survey),
                        new SurveyWalker.Input(map(testCase.get("answers")), map(testCase.get("hidden")), map(testCase.get("assignments"))),
                        Boolean.TRUE.equals(testCase.get("stopAtUnassigned")));
                failures.addAll(walkProblems(name, map(testCase.get("expected")), result));
            } catch (RuntimeException e) {
                failures.add(name + "：抛出异常 " + e);
            }
        }
        assertThat(failures).isEmpty();
    }

    @Test
    void generatedFilesAreUpToDate() throws IOException {
        Map<String, String> files = generatedFiles();
        if (Boolean.getBoolean("conformance.update")) {
            Files.createDirectories(GENERATED);
            for (Map.Entry<String, String> file : files.entrySet()) {
                Files.writeString(GENERATED.resolve(file.getKey()), file.getValue(), StandardCharsets.UTF_8);
            }
            return;
        }
        for (Map.Entry<String, String> file : files.entrySet()) {
            Path path = GENERATED.resolve(file.getKey());
            String existing = Files.exists(path) ? Files.readString(path, StandardCharsets.UTF_8).replace("\r\n", "\n") : null;
            assertThat(existing)
                    .as("%s 已过期，请运行 mvn test -Dtest=ConformanceTest -Dconformance.update=true", path)
                    .isEqualTo(file.getValue());
        }
    }

    private static Map<String, String> generatedFiles() throws IOException {
        Map<String, Object> trees = new LinkedHashMap<>();
        for (Map<String, Object> testCase : list("expressions.json")) {
            Object previous = trees.put((String) testCase.get("name"), tree((String) testCase.get("source")));
            assertThat(previous).as("用例名称重复：%s", testCase.get("name")).isNull();
        }
        Map<String, String> files = new LinkedHashMap<>();
        files.put("expressions.json", pretty(trees));
        Set<String> surveys = new LinkedHashSet<>();
        list("walks.json").forEach(testCase -> surveys.add((String) testCase.get("survey")));
        for (String survey : surveys) {
            files.put(Path.of(survey).getFileName().toString(), pretty(compile(survey)));
        }
        return files;
    }

    private static Map<String, Object> tree(String source) {
        return ExprTree.toTree(ExprParser.parse(source));
    }

    private static Map<String, Object> compile(String survey) {
        Map<String, Object> definition = read(ROOT.resolve(survey).normalize());
        SurveyCompiler.Result result = new SurveyCompiler().compile(SurveyReader.read(definition), CompileOptions.defaults());
        assertThat(result.report().canPublish()).as("%s 有编译错误：%s", survey, result.report().diagnostics()).isTrue();
        return result.compiled();
    }

    private static List<String> walkProblems(String name, Map<String, Object> expected, SurveyWalker.Result result) {
        List<String> problems = new ArrayList<>();
        check(problems, name, "path", expected.get("path"), result.path());
        List<String> items = result.items().stream().map(SurveyWalker.VisibleItem::id).toList();
        check(problems, name, "items", expected.get("items"), items);
        if (!Objects.equals(expected.get("ending"), result.ending())) {
            problems.add(name + "：ending 期望 " + expected.get("ending") + "，实际 " + result.ending());
        }
        if (!Objects.equals(expected.get("pending"), result.pending())) {
            problems.add(name + "：pending 期望 " + expected.get("pending") + "，实际 " + result.pending());
        }
        if (expected.containsKey("required")) {
            check(problems, name, "required", expected.get("required"),
                    result.items().stream().filter(SurveyWalker.VisibleItem::required).map(SurveyWalker.VisibleItem::id).toList());
        }
        if (expected.containsKey("disabled")) {
            check(problems, name, "disabled", expected.get("disabled"),
                    result.items().stream().filter(item -> !item.enabled()).map(SurveyWalker.VisibleItem::id).toList());
        }
        if (expected.containsKey("computed")) {
            map(expected.get("computed")).forEach((key, value) -> check(problems, name, "computed." + key, value, result.computed().get(key)));
        }
        return problems;
    }

    private static void check(List<String> problems, String name, String field, Object expected, Object actual) {
        if (!sameValue(expected, actual)) {
            problems.add(name + "：" + field + " 期望 " + expected + "，实际 " + actual);
        }
    }

    /** 数字按 1e-9 容差比较，列表和 Map 深比较。 */
    private static boolean sameValue(Object expected, Object actual) {
        if (expected == null || actual == null) {
            return expected == actual;
        }
        if (expected instanceof Number a && actual instanceof Number b) {
            return Math.abs(a.doubleValue() - b.doubleValue()) < EPSILON;
        }
        if (expected instanceof List<?> a && actual instanceof List<?> b) {
            if (a.size() != b.size()) {
                return false;
            }
            for (int i = 0; i < a.size(); i++) {
                if (!sameValue(a.get(i), b.get(i))) {
                    return false;
                }
            }
            return true;
        }
        if (expected instanceof Map<?, ?> a && actual instanceof Map<?, ?> b) {
            if (!a.keySet().equals(b.keySet())) {
                return false;
            }
            return a.keySet().stream().allMatch(key -> sameValue(a.get(key), b.get(key)));
        }
        return expected.equals(actual);
    }

    private static String pretty(Object value) {
        return JSON.writerWithDefaultPrettyPrinter().writeValueAsString(value).replace("\r\n", "\n") + "\n";
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> list(String file) throws IOException {
        return JSON.readValue(Files.readString(ROOT.resolve(file), StandardCharsets.UTF_8), List.class);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> read(Path path) {
        try {
            return JSON.readValue(Files.readString(path, StandardCharsets.UTF_8), Map.class);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value) {
        return value == null ? Map.of() : (Map<String, Object>) value;
    }
}
