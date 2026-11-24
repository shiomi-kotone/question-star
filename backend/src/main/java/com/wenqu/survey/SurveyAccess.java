package com.wenqu.survey;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wenqu.common.BusinessException;
import com.wenqu.common.CurrentUser;
import com.wenqu.survey.SurveyEntities.SurveyRow;
import com.wenqu.survey.SurveyMappers.SurveyMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** 管理接口的权限入口：别人的问卷和回收站里的问卷都按不存在处理。（对应功能：NFR-03 数据安全） */
@Component
public class SurveyAccess {

    private final SurveyMapper surveys;
    private final CurrentUser user;

    public SurveyAccess(SurveyMapper surveys, CurrentUser user) {
        this.surveys = surveys;
        this.user = user;
    }

    public SurveyRow active(Long id) {
        return requireActive(surveys.selectOne(Wrappers.<SurveyRow>lambdaQuery()
                .eq(SurveyRow::getId, id)
                .eq(SurveyRow::getOwnerId, user.id())));
    }

    /** 要在事务里调用。锁住问卷行，让状态转换和发布互相排队。 */
    public SurveyRow activeForUpdate(Long id) {
        return requireActive(owned(id, true));
    }

    /** 恢复接口要拿到回收站里的问卷。 */
    public SurveyRow ownedForUpdate(Long id) {
        SurveyRow row = owned(id, true);
        if (row == null) {
            throw notFound();
        }
        return row;
    }

    /** 不加锁，回收站里的也能拿到。彻底删除（MGT-16）前的预览用。 */
    public SurveyRow ownedIncludingTrash(Long id) {
        SurveyRow row = owned(id, false);
        if (row == null) {
            throw notFound();
        }
        return row;
    }

    private SurveyRow owned(Long id, boolean lock) {
        var query = Wrappers.<SurveyRow>lambdaQuery()
                .eq(SurveyRow::getId, id)
                .eq(SurveyRow::getOwnerId, user.id());
        return surveys.selectOne(lock ? query.last("for update") : query);
    }

    private static SurveyRow requireActive(SurveyRow row) {
        if (row == null || row.getDeletedAt() != null) {
            throw notFound();
        }
        return row;
    }

    private static BusinessException notFound() {
        return new BusinessException(HttpStatus.NOT_FOUND, "SURVEY_NOT_FOUND", "找不到这份问卷");
    }
}
