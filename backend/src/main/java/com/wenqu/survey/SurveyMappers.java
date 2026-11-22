package com.wenqu.survey;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.wenqu.survey.SurveyEntities.DistributionRow;
import com.wenqu.survey.SurveyEntities.ResponseRow;
import com.wenqu.survey.SurveyEntities.SurveyRow;
import com.wenqu.survey.SurveyEntities.VersionRow;
import org.apache.ibatis.annotations.Mapper;

public final class SurveyMappers {

    private SurveyMappers() {}

    @Mapper
    public interface SurveyMapper extends BaseMapper<SurveyRow> {}

    @Mapper
    public interface VersionMapper extends BaseMapper<VersionRow> {}

    @Mapper
    public interface DistributionMapper extends BaseMapper<DistributionRow> {}

    @Mapper
    public interface ResponseMapper extends BaseMapper<ResponseRow> {}
}
