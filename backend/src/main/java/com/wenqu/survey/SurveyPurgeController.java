package com.wenqu.survey;

import com.wenqu.survey.PurgeService.Preview;
import com.wenqu.survey.PurgeService.PurgeRecord;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 彻底删除（MGT-16）。只有问卷的创建者能删，而且问卷要先在回收站里。 */
@RestController
@RequestMapping("/api/v1/surveys")
public class SurveyPurgeController {

    private final PurgeService purges;

    public SurveyPurgeController(PurgeService purges) {
        this.purges = purges;
    }

    /** 自己的删除记录。 */
    @GetMapping("/purges")
    public List<PurgeRecord> list() {
        return purges.list();
    }

    /** 删除前看会删掉什么、留下什么。 */
    @GetMapping("/{id}/purge")
    public Preview preview(@PathVariable Long id) {
        return purges.preview(id);
    }

    @PostMapping("/{id}/purge")
    public PurgeRecord purge(@PathVariable Long id, @RequestBody PurgeRequest request) {
        return purges.purge(id, request.confirmTitle());
    }

    /** confirmTitle 是用户输入的问卷标题。 */
    public record PurgeRequest(String confirmTitle) {}
}
