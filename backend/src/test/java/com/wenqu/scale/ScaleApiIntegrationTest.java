package com.wenqu.scale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.wenqu.scale.ScaleMappers.ItemMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * 需要真实 MySQL，设置环境变量 WENQU_IT=1 和 DB_URL 等连接信息后才运行。
 * 普通的 mvn test 不依赖数据库。
 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "WENQU_IT", matches = "1")
class ScaleApiIntegrationTest {

    private static final Path DEMO = Path.of("..", "protocol", "samples", "scale-demo-study-engagement.json");

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ItemMapper items;

    private String demo() throws IOException {
        return Files.readString(DEMO, StandardCharsets.UTF_8);
    }

    @Test
    void healthReportsDatabase() throws Exception {
        mvc.perform(get("/api/v1/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.database.status").value("UP"));
    }

    @Test
    void importListAndScore() throws Exception {
        mvc.perform(post("/api/v1/scales/import").contentType(MediaType.APPLICATION_JSON).content(demo()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.slug").value("demo-study-engagement"));

        mvc.perform(get("/api/v1/scales"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("demo-study-engagement")));

        mvc.perform(post("/api/v1/scales/demo-study-engagement/score")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"answers\":{\"e1\":5,\"e2\":4,\"e3\":2}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value("effort"))
                .andExpect(jsonPath("$[0].value").value(4.33))
                .andExpect(jsonPath("$[2].status").value("insufficient"));
    }

    @Test
    void repeatedImportReplacesChildRows() throws Exception {
        Number id = 0;
        for (int i = 0; i < 2; i++) {
            String body = mvc.perform(post("/api/v1/scales/import").contentType(MediaType.APPLICATION_JSON).content(demo()))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            id = com.jayway.jsonpath.JsonPath.read(body, "$.id");
        }
        // 启动时 ScaleSeeder 还导入了其他量表，这里只数这一份的题目。
        long scaleId = id.longValue();
        assertThat(items.selectCount(com.baomidou.mybatisplus.core.toolkit.Wrappers.<com.wenqu.scale.ScaleChildEntities.ItemRow>lambdaQuery()
                .eq(com.wenqu.scale.ScaleChildEntities.ItemRow::getScaleId, scaleId))).isEqualTo(6);
    }

    @Test
    void invalidScaleReturnsStructuredError() throws Exception {
        String invalid = demo().replace("\"demo\": true", "\"demo\": false");
        mvc.perform(post("/api/v1/scales/import").contentType(MediaType.APPLICATION_JSON).content(invalid))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("SCALE_INVALID"))
                .andExpect(jsonPath("$.details[0].code").value("SCALE_NOT_VERIFIED"));
    }
}
