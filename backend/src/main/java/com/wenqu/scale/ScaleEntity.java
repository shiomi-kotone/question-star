package com.wenqu.scale;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

@Data
@TableName("scale")
public class ScaleEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String slug;
    private String version;
    private String kind;
    private Boolean demo;
    private String nameZh;
    private String nameEn;
    private String abbreviation;
    private String licenseCategory;
    private String licenseUsage;
    private Boolean publicRepoAllowed;
    private String sensitivity;
    private Boolean feedbackAllowed;
    private String transcriptionStatus;
    private String definition;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
