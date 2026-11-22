package com.wenqu.survey;

import com.wenqu.core.pack.ScenarioPacks;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 场景包注册表（EXT-04）只在这里建一次：新建问卷的起始内容、编译时的包规则、/packs 接口都用它。
 * 新增场景包时在这里 .with(new XxxPack())，主流程不用改。
 */
@Configuration
public class PackConfig {

    @Bean
    public ScenarioPacks scenarioPacks() {
        return ScenarioPacks.builtIn();
    }
}
