package com.wenqu.survey;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wenqu.survey.SurveyEntities.DistributionRow;
import com.wenqu.survey.SurveyMappers.DistributionMapper;
import java.security.SecureRandom;
import org.springframework.stereotype.Component;

/** 填写地址里的短码（DST-02）。默认投放和新建的投放用同一种生成方式：8 位，去掉了容易看错的 l、o、0、1。 */
@Component
public class DistributionCodes {

    private static final String CODE_ALPHABET = "abcdefghijkmnpqrstuvwxyz23456789";
    private static final int CODE_LENGTH = 8;

    private final DistributionMapper distributions;
    private final SecureRandom random = new SecureRandom();

    public DistributionCodes(DistributionMapper distributions) {
        this.distributions = distributions;
    }

    public String unused() {
        String code;
        do {
            StringBuilder builder = new StringBuilder(CODE_LENGTH);
            for (int i = 0; i < CODE_LENGTH; i++) {
                builder.append(CODE_ALPHABET.charAt(random.nextInt(CODE_ALPHABET.length())));
            }
            code = builder.toString();
        } while (distributions.exists(Wrappers.<DistributionRow>lambdaQuery().eq(DistributionRow::getCode, code)));
        return code;
    }
}
