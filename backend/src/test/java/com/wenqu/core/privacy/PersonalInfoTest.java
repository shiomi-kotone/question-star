package com.wenqu.core.privacy;

import static org.assertj.core.api.Assertions.assertThat;

import com.wenqu.core.ai.ModelGateway;
import com.wenqu.core.ai.ModelGateway.ModelRequest;
import java.time.Duration;
import org.junit.jupiter.api.Test;

/** 发送前脱敏（AI-08）和存为模板时的个人信息检查（MGT-14）共用的识别规则。 */
class PersonalInfoTest {

    @Test
    void emailsPhonesAndLongNumbersAreReplaced() {
        PersonalInfo.Redaction redaction = PersonalInfo.redact("打电话13812345678或者发邮件 li.ming+ai@mail.example.edu.cn，学号 202312345678，身份证 11010519491231002X。");
        assertThat(redaction.text()).isEqualTo("打电话[手机号]或者发邮件 [邮箱]，学号 [长号码]，身份证 [长号码]。");
        assertThat(redaction.counts()).containsEntry(PersonalInfo.PHONE, 1).containsEntry(PersonalInfo.EMAIL, 1).containsEntry(PersonalInfo.LONG_NUMBER, 2);
        assertThat(redaction.total()).isEqualTo(4);
        // 占位符里没有能再被认出来的东西：处理两遍结果不变
        assertThat(PersonalInfo.redact(redaction.text()).text()).isEqualTo(redaction.text());
        assertThat(PersonalInfo.redact(redaction.text()).total()).isZero();
    }

    @Test
    void statisticsNumbersAreLeftAlone() {
        // 小数的尾数、日期、比例、普通计数都不是个人信息；解读证据里全是这些数字，不能被改坏
        String json = "{\"percent\":33.333333333333336,\"p\":0.13812345678901,\"date\":\"2026-11-22\",\"n\":30,\"r\":-0.516,\"duration\":600000}";
        assertThat(PersonalInfo.redact(json).text()).isEqualTo(json);
        assertThat(PersonalInfo.find("12345678901").size()).isZero();
        assertThat(PersonalInfo.find("23812345678")).isEmpty();
        assertThat(PersonalInfo.redact(null).text()).isNull();
    }

    @Test
    void phoneIsNotCountedTwiceAsALongNumber() {
        assertThat(PersonalInfo.find("13812345678")).singleElement().satisfies(match -> assertThat(match.kind()).isEqualTo(PersonalInfo.PHONE));
        // 17 位以上才可能是证件号：18 位身份证中间恰好有手机号样子的数字，也只算一处长号码
        assertThat(PersonalInfo.find("110105194912310021")).singleElement().satisfies(match -> assertThat(match.kind()).isEqualTo(PersonalInfo.LONG_NUMBER));
    }

    @Test
    void masksKeepOnlyTheEnds() {
        assertThat(PersonalInfo.mask(PersonalInfo.find("13812345678").get(0))).isEqualTo("138****5678");
        assertThat(PersonalInfo.mask(PersonalInfo.find("zhang@example.com").get(0))).isEqualTo("z***@example.com");
        assertThat(PersonalInfo.mask(PersonalInfo.find("202312345678").get(0))).isEqualTo("20********78");
    }

    @Test
    void modelRequestsAreRedactedWhenBuilt() {
        ModelRequest request = new ModelRequest("interview", "interview-1", "系统提示 13812345678 不处理", "填写者说：联系我 13812345678",
                null, ModelGateway.Effort.LOW, 100, Duration.ofSeconds(12));
        assertThat(request.user()).isEqualTo("填写者说：联系我 [手机号]");
        assertThat(request.redactions()).isEqualTo(1);
        // 提示词是项目自己写的，不处理
        assertThat(request.system()).contains("13812345678");
        // 交给备用模型时复制请求，次数保留，不会被清零
        assertThat(request.withoutFirstAttemptTimeout().redactions()).isEqualTo(1);
        assertThat(request.withoutFirstAttemptTimeout().user()).isEqualTo(request.user());
    }
}
