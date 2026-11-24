package com.wenqu.demo;

import com.wenqu.demo.DemoService.DemoResult;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 演示数据（OPS-02）：给当前登录的人新建一份带模拟答卷的演示问卷。一条命令的入口是 scripts/demo/seed_demo.py。 */
@RestController
@RequestMapping("/api/v1/demo")
public class DemoController {

    private final DemoService service;

    public DemoController(DemoService service) {
        this.service = service;
    }

    /** count 默认 120（10～500）；seed 相同时生成同样的答卷。 */
    public record DemoRequest(Integer count, Long seed) {}

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public DemoResult create(@RequestBody(required = false) DemoRequest request) {
        return service.create(request == null ? null : request.count(), request == null ? null : request.seed());
    }
}
