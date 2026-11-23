package com.wenqu.analysis;

import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 前后测追踪（PKG-05）。 */
@RestController
@RequestMapping("/api/v1/surveys/{id}/analysis/paired")
public class PairedController {

    private final PairedService paired;

    public PairedController(PairedService paired) {
        this.paired = paired;
    }

    @GetMapping("/partners")
    public List<PairedService.Partner> partners(@PathVariable Long id) {
        return paired.partners(id);
    }

    @GetMapping("/variables")
    public PairedService.Variables variables(@PathVariable Long id, @RequestParam Long partnerId) {
        return paired.variables(id, partnerId);
    }

    @PostMapping
    public Map<String, Object> run(@PathVariable Long id, @RequestBody PairedService.PairedRequest request) {
        return paired.run(id, request);
    }
}
