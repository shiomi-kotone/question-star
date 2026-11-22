package com.wenqu.core.exchange;

import com.wenqu.core.compiler.CompileReport.ScaleUse;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * 问卷文件（MGT-15）：导出时把问卷定义包进一个带来源和校验和的外壳，导入时认出外壳、核对校验和、对照导出时的量表状态。
 *
 * <p>外壳是 {@code {format, formatVersion, exportedAt, source, scales, checksum, definition}}。导入也接受不带外壳的问卷定义，
 * 方便直接导入 protocol/examples 里的样例或别处写好的 JSON。校验和对“键排序后的紧凑 JSON”算 SHA-256，所以缩进和键的顺序变了不算改过。
 */
public final class SurveyFile {

    public static final String FORMAT = "wenqu.survey";
    public static final int FORMAT_VERSION = 1;
    /** 文件大小上限。最大的样例问卷不到 60 KB，2 MB 足够，又能挡住误选的大文件。 */
    public static final int MAX_BYTES = 2 * 1024 * 1024;

    private static final String CHECKSUM_PREFIX = "sha256:";

    private SurveyFile() {
    }

    /** version 是“草稿”或“第 N 版”，number 是版本号，草稿为 null。 */
    public record Source(String title, String kind, String version, Integer number, String exportedAt) {}

    /** 导出时量表的状态：intact 是完整原题，degraded 是已降级为参照框架。 */
    public record ScaleRef(String scaleId, String version, String name, String status) {}

    /** verified：外壳里的校验和对得上；modified：对不上，文件导出后被改过；none：没有外壳或外壳里没有校验和。 */
    public enum Integrity {
        VERIFIED, MODIFIED, NONE;

        public String wire() {
            return name().toLowerCase();
        }
    }

    /** source 和 scales 只有带外壳的文件才有。 */
    public record Opened(Map<String, Object> definition, Source source, List<ScaleRef> scales, Integrity integrity) {}

    public static final class InvalidFile extends RuntimeException {
        public InvalidFile(String message) {
            super(message);
        }
    }

    public static Map<String, Object> envelope(Map<String, Object> definition, Source source, List<ScaleUse> scales) {
        Map<String, Object> file = new LinkedHashMap<>();
        file.put("format", FORMAT);
        file.put("formatVersion", FORMAT_VERSION);
        file.put("exportedAt", source.exportedAt());
        Map<String, Object> from = new LinkedHashMap<>();
        from.put("title", source.title());
        from.put("kind", source.kind());
        from.put("version", source.version());
        if (source.number() != null) {
            from.put("number", source.number());
        }
        file.put("source", from);
        List<Map<String, Object>> refs = new ArrayList<>();
        for (ScaleUse use : scales) {
            Map<String, Object> ref = new LinkedHashMap<>();
            ref.put("scaleId", use.scaleId());
            ref.put("version", use.version());
            ref.put("name", use.name());
            ref.put("status", use.status());
            refs.add(ref);
        }
        file.put("scales", refs);
        file.put("checksum", checksum(definition));
        file.put("definition", definition);
        return file;
    }

    /** 认出文件是带外壳的问卷文件还是裸的问卷定义。两者都不是时抛 {@link InvalidFile}，消息可以直接给用户看。 */
    @SuppressWarnings("unchecked")
    public static Opened open(Object tree) {
        if (!(tree instanceof Map<?, ?> map)) {
            throw new InvalidFile("文件内容不是 JSON 对象");
        }
        Map<String, Object> root = (Map<String, Object>) map;
        if (!root.containsKey("format")) {
            if (root.containsKey("protocolVersion") || root.containsKey("blocks")) {
                return new Opened(root, null, List.of(), Integrity.NONE);
            }
            throw new InvalidFile("认不出这个文件：它既不是问渠导出的问卷文件，也不是问卷定义");
        }
        if (!FORMAT.equals(root.get("format"))) {
            throw new InvalidFile("这不是问渠的问卷文件（format 是“" + root.get("format") + "”）");
        }
        if (!(root.get("formatVersion") instanceof Number number) || number.doubleValue() != Math.rint(number.doubleValue()) || number.intValue() < 1) {
            throw new InvalidFile("文件缺少有效的 formatVersion");
        }
        if (number.intValue() > FORMAT_VERSION) {
            throw new InvalidFile("文件来自更新版本的问渠（格式第 " + number.intValue() + " 版），这里只认到第 " + FORMAT_VERSION + " 版");
        }
        if (!(root.get("definition") instanceof Map<?, ?> definition)) {
            throw new InvalidFile("文件里没有问卷定义");
        }
        Map<String, Object> body = (Map<String, Object>) definition;
        Integrity integrity = root.get("checksum") instanceof String expected
                ? (expected.equals(checksum(body)) ? Integrity.VERIFIED : Integrity.MODIFIED)
                : Integrity.NONE;
        return new Opened(body, source(root.get("source"), root.get("exportedAt")), scales(root.get("scales")), integrity);
    }

    private static Source source(Object value, Object exportedAt) {
        if (!(value instanceof Map<?, ?> map)) {
            return null;
        }
        Integer number = map.get("number") instanceof Number n ? n.intValue() : null;
        return new Source(string(map.get("title")), string(map.get("kind")), string(map.get("version")), number, string(exportedAt));
    }

    private static List<ScaleRef> scales(Object value) {
        List<ScaleRef> refs = new ArrayList<>();
        if (value instanceof List<?> list) {
            for (Object entry : list) {
                if (entry instanceof Map<?, ?> map && map.get("scaleId") instanceof String id) {
                    refs.add(new ScaleRef(id, string(map.get("version")), string(map.get("name")), string(map.get("status"))));
                }
            }
        }
        return refs;
    }

    private static String string(Object value) {
        return value instanceof String text ? text : null;
    }

    /** meta.kind 在这里有对应的场景包时返回它，否则返回 null，由调用方改用默认类型并说明。 */
    public static String kind(Map<String, Object> definition, Set<String> known) {
        if (definition.get("meta") instanceof Map<?, ?> meta && meta.get("kind") instanceof String kind && known.contains(kind)) {
            return kind;
        }
        return null;
    }

    /**
     * 对照导出时和这里编译出的量表状态。导出时是完整原题、这里却降级了，说明这里的量表库没有这份量表或版本不同，
     * 要明确告诉用户：报告里不能再说“使用了某某量表”。
     */
    public static List<String> scaleNotes(List<ScaleRef> exported, List<ScaleUse> here) {
        Map<String, ScaleRef> before = new LinkedHashMap<>();
        exported.forEach(ref -> before.put(ref.scaleId() + "@" + ref.version(), ref));
        List<String> notes = new ArrayList<>();
        for (ScaleUse use : here) {
            if ("intact".equals(use.status())) {
                continue;
            }
            ScaleRef ref = before.get(use.scaleId() + "@" + use.version());
            String name = ref != null && ref.name() != null ? ref.name() : use.name();
            String reason = use.issues().isEmpty() ? "原题对不上" : use.issues().get(0);
            if (ref != null && "intact".equals(ref.status())) {
                notes.add("“" + name + "”导出时是完整原题，在这里不是：" + reason + "。这组题将按参照框架处理，报告里不能说使用了原量表");
            } else {
                notes.add("“" + name + "”按参照框架处理：" + reason);
            }
        }
        return notes;
    }

    /** 下载文件名：标题去掉文件名里不能用的字符，加上版本。 */
    public static String filename(String title, Integer number) {
        String safe = title == null ? "" : title.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "").strip();
        if (safe.isEmpty()) {
            safe = "问卷";
        }
        if (safe.length() > 60) {
            safe = safe.substring(0, 60);
        }
        return safe + "-" + (number == null ? "草稿" : "v" + number) + ".wenqu.json";
    }

    public static String checksum(Object definition) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(canonical(definition).getBytes(StandardCharsets.UTF_8));
            return CHECKSUM_PREFIX + HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * 键排序的紧凑 JSON。整数值的小数（1.0）写成整数，这样文件被别的工具重新格式化后校验和不变。
     */
    public static String canonical(Object value) {
        StringBuilder out = new StringBuilder();
        write(out, value);
        return out.toString();
    }

    private static void write(StringBuilder out, Object value) {
        switch (value) {
            case null -> out.append("null");
            case Map<?, ?> map -> {
                Map<String, Object> sorted = new TreeMap<>();
                map.forEach((key, entry) -> sorted.put(String.valueOf(key), entry));
                out.append('{');
                boolean first = true;
                for (Map.Entry<String, Object> entry : sorted.entrySet()) {
                    if (!first) {
                        out.append(',');
                    }
                    first = false;
                    string(out, entry.getKey());
                    out.append(':');
                    write(out, entry.getValue());
                }
                out.append('}');
            }
            case List<?> list -> {
                out.append('[');
                for (int i = 0; i < list.size(); i++) {
                    if (i > 0) {
                        out.append(',');
                    }
                    write(out, list.get(i));
                }
                out.append(']');
            }
            case String text -> string(out, text);
            case Boolean bool -> out.append(bool);
            case Number number -> out.append(number(number));
            default -> string(out, String.valueOf(value));
        }
    }

    private static String number(Number number) {
        if (number instanceof Integer || number instanceof Long || number instanceof Short || number instanceof Byte || number instanceof BigInteger) {
            return number.toString();
        }
        BigDecimal decimal = number instanceof BigDecimal big ? big : new BigDecimal(number.toString());
        decimal = decimal.stripTrailingZeros();
        return decimal.scale() <= 0 ? decimal.toBigInteger().toString() : decimal.toPlainString();
    }

    private static void string(StringBuilder out, String text) {
        out.append('"');
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        out.append('"');
    }
}
