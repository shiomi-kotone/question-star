package com.wenqu.distribution;

import com.wenqu.distribution.QuotaService.QuotaView;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 配额（DST-10），见 docs/接口约定.md。 */
@RestController
@RequestMapping("/api/v1")
public class QuotaController {

    private final QuotaService service;

    public QuotaController(QuotaService service) {
        this.service = service;
    }

    public record CreateRequest(String name, String condition, Object limit) {}

    @GetMapping("/surveys/{surveyId}/quotas")
    public List<QuotaView> list(@PathVariable Long surveyId) {
        return service.list(surveyId);
    }

    @PostMapping("/surveys/{surveyId}/quotas")
    @ResponseStatus(HttpStatus.CREATED)
    public QuotaView create(@PathVariable Long surveyId, @RequestBody CreateRequest request) {
        return service.create(surveyId, request.name(), request.condition(), request.limit());
    }

    @PatchMapping("/quotas/{id}")
    public QuotaView update(@PathVariable Long id, @RequestBody Map<String, Object> patch) {
        return service.update(id, patch);
    }

    @DeleteMapping("/quotas/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        service.delete(id);
    }
}
