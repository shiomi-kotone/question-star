package com.wenqu.analysis;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 研究问题的计划分析（RES-06）：编辑时的可选变量。执行在研究报告里（{@link ReportService}）。 */
@RestController
@RequestMapping("/api/v1/surveys/{id}/plan-variables")
public class PlanController {

    private final PlannedAnalysisService planned;

    public PlanController(PlannedAnalysisService planned) {
        this.planned = planned;
    }

    @GetMapping
    public PlannedAnalysisService.Variables variables(@PathVariable Long id) {
        return planned.variables(id);
    }
}
