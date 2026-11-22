package com.wenqu.survey;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/** 问卷、版本、投放、答卷四张表。JSON 列用 String 存，转换见 JsonColumns。 */
public final class SurveyEntities {

    private SurveyEntities() {}

    @Data
    @TableName("survey")
    public static class SurveyRow {
        @TableId(type = IdType.AUTO)
        private Long id;

        private Long ownerId;
        private String title;
        private String kind;
        private String state;
        private Long draftVersionId;
        private Long publishedVersionId;
        private LocalDateTime deletedAt;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;
    }

    @Data
    @TableName("survey_version")
    public static class VersionRow {
        @TableId(type = IdType.AUTO)
        private Long id;

        private Long surveyId;
        private Integer number;
        private Boolean isDraft;
        private Integer revision;
        private String definition;
        private String compiled;
        private String checkReport;
        private LocalDateTime publishedAt;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;
    }

    @Data
    @TableName("distribution")
    public static class DistributionRow {
        @TableId(type = IdType.AUTO)
        private Long id;

        private Long surveyId;
        private String name;
        private String channel;
        private String code;
        private String state;
        private LocalDateTime opensAt;
        private LocalDateTime closesAt;
        private Integer maxResponses;
        private String repeatLimit;
        /** 访问密码的 PBKDF2 哈希（DST-07），不对外返回。 */
        private String passwordHash;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;
    }

    @Data
    @TableName("response")
    public static class ResponseRow {
        @TableId(type = IdType.AUTO)
        private Long id;

        private Long surveyId;
        private Long versionId;
        private Long distributionId;
        private String clientToken;
        private String state;
        private Boolean isTest;
        private String answers;
        private String assignments;
        private String computed;
        private String path;
        private String ending;
        private String hiddenFields;
        private String deviceHash;
        private Long durationMs;
        private String qualityFlags;
        /** 回执码的哈希（FIL-14），码本身不保存。 */
        private String receiptHash;
        private LocalDateTime startedAt;
        private LocalDateTime submittedAt;
        private LocalDateTime updatedAt;
    }
}
