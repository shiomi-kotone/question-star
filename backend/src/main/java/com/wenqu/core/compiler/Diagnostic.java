package com.wenqu.core.compiler;

/** 一条编译结果。错误阻止发布，警告确认后可以发布，提示只显示（CHK-08）。 */
public record Diagnostic(String code, Severity severity, String message, Location location) {

    public enum Severity {
        ERROR("error"), WARNING("warning"), HINT("hint");

        private final String wire;

        Severity(String wire) {
            this.wire = wire;
        }

        public String wire() {
            return wire;
        }
    }

    /** kind 是 survey、item、block、ending、variable、flow、rq 之一。field 和 offset 用于定位到表达式的具体字符。 */
    public record Location(String kind, String id, String field, Integer offset, Integer length) {
        public static Location of(String kind, String id) {
            return new Location(kind, id, null, null, null);
        }

        public static Location of(String kind, String id, String field) {
            return new Location(kind, id, field, null, null);
        }
    }

    public boolean isError() {
        return severity == Severity.ERROR;
    }
}
