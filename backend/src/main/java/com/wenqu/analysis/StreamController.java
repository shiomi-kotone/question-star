package com.wenqu.analysis;

import com.wenqu.analysis.StreamService.Stream;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 水流图（ANA-18、ANA-11），页面 P-44。 */
@RestController
@RequestMapping("/api/v1")
public class StreamController {

    private final StreamService stream;

    public StreamController(StreamService stream) {
        this.stream = stream;
    }

    @GetMapping("/surveys/{id}/analysis/stream")
    public Stream stream(@PathVariable Long id, @RequestParam(required = false) Long versionId) {
        return stream.stream(id, versionId);
    }
}
