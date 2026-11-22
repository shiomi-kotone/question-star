package com.wenqu.template;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.time.LocalDateTime;
import lombok.Data;
import org.apache.ibatis.annotations.Mapper;

/** 用户存的模板（MGT-14），表结构见迁移 V7。 */
public final class TemplateEntities {

    private TemplateEntities() {
    }

    @Data
    @TableName("survey_template")
    public static class TemplateRow {
        @TableId(type = IdType.AUTO)
        private Long id;

        private Long ownerId;
        private String name;
        private String description;
        private String kind;
        private Boolean shared;
        private String definition;
        private String facts;
        private Long sourceSurveyId;
        private Integer sourceVersion;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;
    }

    @Mapper
    public interface TemplateMapper extends BaseMapper<TemplateRow> {}
}
