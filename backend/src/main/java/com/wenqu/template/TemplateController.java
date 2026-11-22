package com.wenqu.template;

import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 模板中心（MGT-13）和存为模板（MGT-14）。key 是 builtin:xxx 或数字编号。 */
@RestController
@RequestMapping("/api/v1")
public class TemplateController {

    private final TemplateService templates;

    public TemplateController(TemplateService templates) {
        this.templates = templates;
    }

    @GetMapping("/templates")
    public List<TemplateService.TemplateCard> list() {
        return templates.list();
    }

    @GetMapping("/templates/{key}")
    public TemplateService.TemplateDetail detail(@PathVariable String key) {
        return templates.detail(key);
    }

    @PatchMapping("/templates/{key}")
    public TemplateService.TemplateCard update(@PathVariable String key, @RequestBody TemplateService.UpdateRequest request) {
        return templates.update(key, request);
    }

    @DeleteMapping("/templates/{key}")
    public ResponseEntity<Void> delete(@PathVariable String key) {
        templates.delete(key);
        return ResponseEntity.noContent().build();
    }

    /** 存为模板前看看会去掉什么、有没有个人信息。 */
    @PostMapping("/surveys/{id}/template/check")
    public TemplateService.CheckView check(@PathVariable Long id, @RequestBody TemplateService.SaveRequest request) {
        return templates.check(id, request);
    }

    @PostMapping("/surveys/{id}/template")
    public ResponseEntity<TemplateService.TemplateCard> save(@PathVariable Long id, @RequestBody TemplateService.SaveRequest request) {
        return ResponseEntity.status(201).body(templates.save(id, request));
    }
}
