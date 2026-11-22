package com.wenqu.ai;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.ai.ModelGateway;
import com.wenqu.core.ai.ModelGateway.ModelUnavailableException.Kind;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/** AI-07：主模型失败、备用成功时，两次尝试各记一条，channel 分得清。需要真实 MySQL。 */
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "WENQU_IT", matches = "1")
class AiCallChannelIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    /** 两条线路用同一个模型名，只靠 model 列分不出来。 */
    private static ModelGateway fake(String text) {
        return new ModelGateway() {
            @Override
            public ModelResponse complete(ModelRequest request) {
                if (text == null) {
                    throw new ModelUnavailableException(Kind.QUOTA, "模型服务返回 HTTP 429：quota");
                }
                return new ModelResponse(text, "gemini-4-hydrogen", 3, 4);
            }

            @Override
            public boolean available() {
                return true;
            }

            @Override
            public String modelName() {
                return "gemini-4-hydrogen";
            }
        };
    }

    private List<Map<String, Object>> rows(String feature) {
        return jdbc.queryForList("SELECT model, channel, status, input_tokens, error FROM ai_call WHERE feature = ? ORDER BY id", feature);
    }

    private static ModelGateway.ModelRequest request(String feature) {
        return new ModelGateway.ModelRequest(feature, "v1", "系统", "用户", null, ModelGateway.Effort.LOW, 100);
    }

    @Test
    void failedPrimaryAndSuccessfulFallbackAreBothRecorded() {
        String feature = "it-" + UUID.randomUUID().toString().substring(0, 8);
        ModelGateway gateway = new FallbackModelGateway(new RecordingModelGateway(fake(null), jdbc, RecordingModelGateway.PRIMARY),
                new RecordingModelGateway(fake("{}"), jdbc, RecordingModelGateway.FALLBACK));

        assertThat(gateway.complete(request(feature)).text()).isEqualTo("{}");

        List<Map<String, Object>> rows = rows(feature);
        assertThat(rows).hasSize(2);
        assertThat(rows.get(0)).containsEntry("model", "gemini-4-hydrogen").containsEntry("channel", "primary").containsEntry("status", "failed")
                .containsEntry("error", "模型服务返回 HTTP 429：quota");
        assertThat(rows.get(1)).containsEntry("model", "gemini-4-hydrogen").containsEntry("channel", "fallback").containsEntry("status", "ok")
                .containsEntry("input_tokens", 3L);
    }

    /** 调用记录写明发送前遮掉了几处个人信息（AI-08），只有数量，没有内容。 */
    @Test
    void redactionCountIsRecorded() {
        String feature = "it-" + UUID.randomUUID().toString().substring(0, 8);
        ModelGateway gateway = new RecordingModelGateway(fake("{}"), jdbc, RecordingModelGateway.PRIMARY);

        gateway.complete(new ModelGateway.ModelRequest(feature, "v1", "系统", "电话 13812345678，邮箱 a@b.cn", null, ModelGateway.Effort.LOW, 100));

        assertThat(jdbc.queryForObject("SELECT redacted FROM ai_call WHERE feature = ?", Integer.class, feature)).isEqualTo(2);
    }

    @Test
    void withoutFallbackCallsArePrimary() {
        String feature = "it-" + UUID.randomUUID().toString().substring(0, 8);
        ModelGateway gateway = new RecordingModelGateway(fake("{}"), jdbc, RecordingModelGateway.PRIMARY);

        gateway.complete(request(feature));

        assertThat(rows(feature)).singleElement().satisfies(row -> assertThat(row).containsEntry("channel", "primary").containsEntry("status", "ok"));
    }
}
