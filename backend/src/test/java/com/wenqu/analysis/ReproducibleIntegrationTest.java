package com.wenqu.analysis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.json.JsonMapper;

/**
 * 可复现包（RPT-10）。需要真实 MySQL。最后一步真的运行包里的 reproduce.py：它只用 Python 标准库，
 * 从 analysis_columns.csv 重算全部统计，和页面结果逐项比对。这台机器没有 Python 时跳过这一步。
 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "WENQU_IT", matches = "1")
class ReproducibleIntegrationTest {

    private static final String API = "/api/v1";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JsonMapper json;

    @TempDir
    Path folder;

    private static Map<String, Object> choices(String... values) {
        List<Map<String, Object>> list = new ArrayList<>();
        for (String value : values) {
            list.add(Map.of("value", value, "label", "选项" + value));
        }
        return Map.of("choices", list);
    }

    private static Map<String, Object> item(String id, String code, String type, Map<String, Object> props) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", id);
        item.put("code", code);
        item.put("type", type);
        item.put("title", "题目" + code);
        item.put("props", props);
        return item;
    }

    @Test
    void packageReproducesThePageNumbers() throws Exception {
        long id = ((Number) JsonPath.read(text(send(post(API + "/surveys"), Map.of("title", "可复现包测试", "kind", "survey"))
                .andExpect(status().isCreated())), "$.id")).longValue();
        List<Map<String, Object>> columns = List.of(Map.of("value", "1", "label", "差", "score", 1), Map.of("value", "2", "label", "中", "score", 2),
                Map.of("value", "3", "label", "好", "score", 3), Map.of("value", "4", "label", "很好", "score", 4), Map.of("value", "5", "label", "极好", "score", 5));
        Map<String, Object> definition = Map.of("protocolVersion", "1.0",
                "meta", Map.of("title", "可复现包测试", "kind", "survey", "language", "zh-CN"),
                "variables", List.of(Map.of("name", "总分", "type", "number", "expr", "{满意} + {推荐}")),
                "blocks", List.of(Map.of("id", "b1", "title", "第一页", "items", List.of(
                        item("i1", "年级", "single_choice", choices("1", "2", "3", "4")),
                        item("i2", "组", "single_choice", choices("1", "2")),
                        item("i3", "满意", "likert", Map.of("levels", 5)),
                        item("i4", "时长", "number", Map.of()),
                        item("i5", "推荐", "nps", Map.of()),
                        item("i6", "用途", "multiple_choice", choices("a", "b", "c")),
                        item("i7", "评价", "matrix_single", Map.of("rows", List.of(Map.of("value", "r1", "label", "讲解"), Map.of("value", "r2", "label", "作业")),
                                "columns", columns))))),
                "flow", List.of(Map.of("type", "block", "block", "b1"), Map.of("type", "end", "ending", "end_ok")),
                "endings", List.of(Map.of("id", "end_ok", "title", "结束")));
        send(put(API + "/surveys/" + id + "/draft"), Map.of("revision", 0, "definition", definition)).andExpect(status().isOk());
        send(post(API + "/surveys/" + id + "/publish"), Map.of("acknowledgeWarnings", true)).andExpect(status().isOk());
        String code = JsonPath.read(text(send(get(API + "/surveys/" + id), null)), "$.fillCode");
        for (int i = 0; i < 30; i++) {
            Map<String, Object> answers = new LinkedHashMap<>();
            answers.put("年级", String.valueOf(i % 4 + 1));
            answers.put("组", i % 2 == 0 ? "1" : "2");
            answers.put("满意", 1 + i * 7 % 5);
            if (i % 10 != 9) {
                answers.put("时长", 2 + i * 3 % 11 + i % 2 * 2);
            }
            answers.put("推荐", i * 5 % 11);
            answers.put("用途", i % 3 == 0 ? List.of("a") : i % 3 == 1 ? List.of("a", "b") : List.of("c"));
            answers.put("评价", Map.of("r1", String.valueOf(i % 5 + 1), "r2", String.valueOf(i * 2 % 5 + 1)));
            String token = UUID.randomUUID().toString();
            send(post(API + "/public/f/" + code + "/sessions"), Map.of("clientToken", token, "hidden", Map.of())).andExpect(status().isOk());
            send(post(API + "/public/sessions/" + token + "/submit"), Map.of("answers", answers, "durationMs", 600000)).andExpect(status().isOk());
        }

        Map<String, Object> request = Map.of(
                "crosstabs", List.of(Map.of("row", "年级", "column", "组")),
                "comparisons", List.of(Map.of("group", "组", "outcome", "满意"), Map.of("group", "年级", "outcome", "时长")),
                "correlation", Map.of("variables", List.of("满意", "时长", "推荐", "总分")));
        ResultActions response = send(post(API + "/surveys/" + id + "/analysis/package"), request)
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/zip"))
                .andExpect(header().string("Content-Disposition", Matchers.containsString("filename*=UTF-8''")));
        Map<String, byte[]> files = unzip(response.andReturn().getResponse().getContentAsByteArray());
        assertThat(files).containsOnlyKeys("README.md", "survey.wenqu.json", "responses.csv", "analysis_columns.csv", "analysis.json", "reproduce.py",
                "manifest.json");

        // manifest 里的哈希和文件一致
        Map<String, Object> manifest = json.readValue(files.get("manifest.json"), Map.class);
        @SuppressWarnings("unchecked")
        Map<String, String> hashes = (Map<String, String>) manifest.get("files");
        hashes.forEach((name, hash) -> assertThat(ReproducibleService.sha256(files.get(name))).as(name).isEqualTo(hash));

        // 核对清单覆盖了每一种统计；包含关系的对（总分—满意、总分—推荐）不进 Holm
        String analysis = new String(files.get("analysis.json"), StandardCharsets.UTF_8);
        List<String> kinds = JsonPath.read(analysis, "$.checks[*].kind");
        assertThat(kinds).contains("numeric", "options", "multi", "nps", "crosstab", "compare", "correlation");
        assertThat((Integer) JsonPath.read(analysis, "$.n")).isEqualTo(30);
        List<Boolean> tested = JsonPath.read(analysis, "$.checks[?(@.kind == 'correlation')].expected.pairs[*].tested");
        // 对的顺序：满意—时长、满意—推荐、满意—总分、时长—推荐、时长—总分、推荐—总分
        assertThat(tested).containsExactly(true, true, false, true, true, false);
        String columnsCsv = new String(files.get("analysis_columns.csv"), StandardCharsets.UTF_8);
        assertThat(columnsCsv).startsWith("﻿response_id,").contains("num:满意", "cat:用途", "num:评价.r1", "grp:组", "var:总分");
        // 问卷快照能被导入（MGT-15 的格式）
        assertThat(JsonPath.<String>read(new String(files.get("survey.wenqu.json"), StandardCharsets.UTF_8), "$.format")).isEqualTo("wenqu.survey");

        // 真的运行脚本
        String python = python();
        Assumptions.assumeTrue(python != null, "这台机器没有 Python，跳过运行 reproduce.py");
        for (Map.Entry<String, byte[]> file : files.entrySet()) {
            Files.write(folder.resolve(file.getKey()), file.getValue());
        }
        Run ok = run(python);
        assertThat(ok.exit()).as(ok.output()).isZero();
        assertThat(ok.output()).contains("文件完整性：6 个文件的 SHA-256 都和清单一致", "结果：全部").doesNotContain("不一致");

        // 改了数据：哈希对不上，退出码为 1
        Path data = folder.resolve("analysis_columns.csv");
        Files.writeString(data, Files.readString(data, StandardCharsets.UTF_8).replaceFirst("\r\n(\\d+),", "\r\n$1,9,"), StandardCharsets.UTF_8);
        Run tampered = run(python);
        assertThat(tampered.exit()).isEqualTo(1);
        assertThat(tampered.output()).contains("和清单不符");
    }

    private record Run(int exit, String output) {}

    private Run run(String python) throws IOException, InterruptedException {
        Process process = new ProcessBuilder(python, "reproduce.py").directory(folder.toFile()).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertThat(process.waitFor(60, TimeUnit.SECONDS)).isTrue();
        return new Run(process.exitValue(), output);
    }

    private static String python() {
        for (String candidate : List.of("python", "python3")) {
            try {
                Process process = new ProcessBuilder(candidate, "--version").redirectErrorStream(true).start();
                if (process.waitFor(10, TimeUnit.SECONDS) && process.exitValue() == 0) {
                    return candidate;
                }
            } catch (IOException e) {
                // 试下一个
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
        }
        return null;
    }

    private static Map<String, byte[]> unzip(byte[] zip) throws IOException {
        Map<String, byte[]> files = new LinkedHashMap<>();
        try (ZipInputStream input = new ZipInputStream(new ByteArrayInputStream(zip), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = input.getNextEntry()) != null) {
                files.put(entry.getName(), input.readAllBytes());
            }
        }
        return files;
    }

    private ResultActions send(MockHttpServletRequestBuilder request, Object body) throws Exception {
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mvc.perform(request);
    }

    private static String text(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }
}
