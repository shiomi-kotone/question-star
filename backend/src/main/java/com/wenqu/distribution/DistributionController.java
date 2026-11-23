package com.wenqu.distribution;

import com.wenqu.distribution.DistributionService.DistributionView;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 投放管理接口（DST-01～08、12、16），见 docs/接口约定.md 第四节。 */
@RestController
@RequestMapping("/api/v1")
public class DistributionController {

    private final DistributionService service;

    public DistributionController(DistributionService service) {
        this.service = service;
    }

    @GetMapping("/surveys/{surveyId}/distributions")
    public List<DistributionView> list(@PathVariable Long surveyId) {
        return service.list(surveyId);
    }

    @PostMapping("/surveys/{surveyId}/distributions")
    @ResponseStatus(HttpStatus.CREATED)
    public DistributionView create(@PathVariable Long surveyId, @RequestBody CreateRequest request) {
        return service.create(surveyId, request.name(), request.channel());
    }

    @GetMapping("/distributions/{id}")
    public DistributionView get(@PathVariable Long id) {
        return service.get(id);
    }

    /** 只改出现的字段，见 DistributionService.update。 */
    @PatchMapping("/distributions/{id}")
    public DistributionView update(@PathVariable Long id, @RequestBody Map<String, Object> patch) {
        return service.update(id, patch);
    }

    @PostMapping("/distributions/{id}/pause")
    public DistributionView pause(@PathVariable Long id) {
        return service.setState(id, "paused");
    }

    @PostMapping("/distributions/{id}/resume")
    public DistributionView resume(@PathVariable Long id) {
        return service.setState(id, "open");
    }

    /** channel 不填时是公开链接（link），roster 是名单链接。 */
    public record CreateRequest(String name, String channel) {}

    /** 渠道分析（DST-16）。 */
    @GetMapping("/surveys/{surveyId}/distributions/compare")
    public com.wenqu.core.stats.ChannelComparison.Result compare(@PathVariable Long surveyId) {
        return service.compare(surveyId);
    }
}
