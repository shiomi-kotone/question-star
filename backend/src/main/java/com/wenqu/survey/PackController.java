package com.wenqu.survey;

import com.wenqu.core.pack.ScenarioPack;
import com.wenqu.core.pack.ScenarioPacks;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 场景包列表（PKG-01）：新建问卷时的类型选项，以及问卷页导航要显示哪些专属页面。 */
@RestController
@RequestMapping("/api/v1/packs")
public class PackController {

    private final ScenarioPacks packs;

    public PackController(ScenarioPacks packs) {
        this.packs = packs;
    }

    @GetMapping
    public List<PackView> list() {
        return packs.all().stream().map(PackController::view).toList();
    }

    private static PackView view(ScenarioPack pack) {
        return new PackView(pack.kind(), pack.label(), pack.summary(), new TreeSet<>(pack.features()), pack.pages());
    }

    public record PackView(String kind, String label, String summary, Set<String> features, List<String> pages) {}
}
