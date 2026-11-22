package com.wenqu.scale;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.wenqu.scale.ScaleChildEntities.DimensionRow;
import com.wenqu.scale.ScaleChildEntities.ItemRow;
import com.wenqu.scale.ScaleChildEntities.ScoreRow;
import org.apache.ibatis.annotations.Mapper;

public final class ScaleMappers {

    private ScaleMappers() {}

    @Mapper
    public interface ScaleMapper extends BaseMapper<ScaleEntity> {}

    @Mapper
    public interface DimensionMapper extends BaseMapper<DimensionRow> {}

    @Mapper
    public interface ItemMapper extends BaseMapper<ItemRow> {}

    @Mapper
    public interface ScoreMapper extends BaseMapper<ScoreRow> {}
}
