package com.wenqu.core.compiler;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 编译报告，格式见 docs/功能细化.md 第二节。 */
public record CompileReport(List<Diagnostic> diagnostics, List<PathSummary> paths, boolean pathsTruncated, List<ScaleUse> scales, List<VariableRange> ranges) {

    public record PathSummary(String id, String label, int itemCount, int minSeconds, int maxSeconds, List<String> nodes) {
    }

    /** 问卷使用的一份成熟量表。status 是 intact（完整）或 degraded（已降级为参照框架，SCL-06）。 */
    public record ScaleUse(String scaleId, String version, String name, String status, List<String> issues) {
    }

    /** 数值计算变量在全部作答时的取值范围，由表达式推出（PKG-06）。结果页画分数条、编辑器显示范围时用。 */
    public record VariableRange(String name, String label, double min, double max) {
    }

    public boolean canPublish() {
        return diagnostics.stream().noneMatch(Diagnostic::isError);
    }

    public Map<String, Object> toTree() {
        Map<String, Object> tree = new LinkedHashMap<>();
        tree.put("canPublish", canPublish());
        tree.put("diagnostics", diagnostics.stream().map(CompileReport::diagnostic).toList());
        tree.put("paths", paths.stream().map(CompileReport::path).toList());
        tree.put("pathsTruncated", pathsTruncated);
        tree.put("scales", scales.stream().map(CompileReport::scale).toList());
        tree.put("ranges", ranges.stream().map(CompileReport::range).toList());
        return tree;
    }

    private static Map<String, Object> diagnostic(Diagnostic diagnostic) {
        Map<String, Object> tree = new LinkedHashMap<>();
        tree.put("code", diagnostic.code());
        tree.put("severity", diagnostic.severity().wire());
        tree.put("message", diagnostic.message());
        Map<String, Object> location = new LinkedHashMap<>();
        location.put("kind", diagnostic.location().kind());
        location.put("id", diagnostic.location().id());
        if (diagnostic.location().field() != null) {
            location.put("field", diagnostic.location().field());
        }
        if (diagnostic.location().offset() != null) {
            location.put("offset", diagnostic.location().offset());
            location.put("length", diagnostic.location().length());
        }
        tree.put("location", location);
        return tree;
    }

    private static Map<String, Object> range(VariableRange range) {
        Map<String, Object> tree = new LinkedHashMap<>();
        tree.put("name", range.name());
        tree.put("label", range.label());
        tree.put("min", range.min());
        tree.put("max", range.max());
        return tree;
    }

    private static Map<String, Object> scale(ScaleUse use) {
        Map<String, Object> tree = new LinkedHashMap<>();
        tree.put("scaleId", use.scaleId());
        tree.put("version", use.version());
        tree.put("name", use.name());
        tree.put("status", use.status());
        tree.put("issues", use.issues());
        return tree;
    }

    private static Map<String, Object> path(PathSummary path) {
        Map<String, Object> tree = new LinkedHashMap<>();
        tree.put("id", path.id());
        tree.put("label", path.label());
        tree.put("itemCount", path.itemCount());
        tree.put("seconds", Map.of("min", path.minSeconds(), "max", path.maxSeconds()));
        tree.put("nodes", path.nodes());
        return tree;
    }
}
