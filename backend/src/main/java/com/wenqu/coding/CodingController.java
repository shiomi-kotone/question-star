package com.wenqu.coding;

import com.wenqu.coding.CodingService.CodableItem;
import com.wenqu.coding.CodingService.Code;
import com.wenqu.coding.CodingService.View;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 开放题编码（RSP-07）。AI 建议的接口在 /ai 下（AI-15），这里的都不依赖 AI。 */
@RestController
@RequestMapping("/api/v1/surveys/{id}/coding")
public class CodingController {

    private final CodingService coding;

    public CodingController(CodingService coding) {
        this.coding = coding;
    }

    @GetMapping
    public List<CodableItem> items(@PathVariable Long id) {
        return coding.items(id);
    }

    @GetMapping("/{item}")
    public View view(@PathVariable Long id, @PathVariable String item, @RequestParam(defaultValue = "1") int page,
                     @RequestParam(defaultValue = "20") int size) {
        return coding.view(id, item, page, size);
    }

    @PostMapping("/{item}/codes")
    @ResponseStatus(HttpStatus.CREATED)
    public Code addCode(@PathVariable Long id, @PathVariable String item, @RequestBody CodeRequest request) {
        return coding.addCode(id, item, request.label(), request.description(), request.source());
    }

    @DeleteMapping("/codes/{codeId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteCode(@PathVariable Long id, @PathVariable long codeId) {
        coding.deleteCode(id, codeId);
    }

    @PutMapping("/{item}/answers/{responseId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void setCodes(@PathVariable Long id, @PathVariable String item, @PathVariable long responseId, @RequestBody AnswerRequest request) {
        coding.setHumanCodes(id, item, responseId, request.codeIds());
    }

    /** source 为 ai 表示这是采纳的 AI 建议，缺省 human。 */
    public record CodeRequest(String label, String description, String source) {}

    public record AnswerRequest(List<Long> codeIds) {}
}
