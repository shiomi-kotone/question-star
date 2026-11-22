package com.wenqu.scale;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import lombok.Data;

/** 量表的三张读模型表，导入时由定义重建，不单独修改。 */
public final class ScaleChildEntities {

    private ScaleChildEntities() {}

    @Data
    @TableName("scale_dimension")
    public static class DimensionRow {
        @TableId(type = IdType.AUTO)
        private Long id;
        private Long scaleId;
        private String code;
        private String nameZh;
        private String nameEn;
        private BigDecimal alpha;
        private Integer sortOrder;
    }

    @Data
    @TableName("scale_item")
    public static class ItemRow {
        @TableId(type = IdType.AUTO)
        private Long id;
        private Long scaleId;
        private String dimensionCode;
        private String code;
        private String textZh;
        private String textEn;
        private String textHash;
        private Boolean reverseScored;
        private String responseScale;
        private Integer sortOrder;
    }

    @Data
    @TableName("scale_score")
    public static class ScoreRow {
        @TableId(type = IdType.AUTO)
        private Long id;
        private Long scaleId;
        private String code;
        private String labelZh;
        private String aggregate;
        private String missingPolicy;
        private String transformType;
        private Boolean hasNorm;
        private Integer sortOrder;
    }
}
