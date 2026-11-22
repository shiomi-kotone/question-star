package com.wenqu.model;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 模型一致性检查（NFR-08）：读 docs/领域模型.md 里的 Mermaid 类图，和代码、数据库迁移逐一核对。
 *
 * <pre>
 * 普通类        代码里必须有同名的类、record、接口或枚举；图里画的方法（+名字(…)）必须在声明它的源文件里找得到
 * %% entity:    持久化实体，写成 “%% entity: Survey=survey, User=user_account”。核对 Flyway 迁移里有这张表，
 *               图里画的属性（驼峰）都要是表里的列（下划线）；实体上的操作由服务实现，不核对
 * %% code:      图里的名字和代码不同时写映射，比如嵌套类 “%% code: FlowResult=FlowStream.Result”：
 *               核对代码里有 Result，而且和 FlowStream 声明在同一个文件里
 * %% planned:   设计了还没实现的类，写成 “%% planned: Quota、Invitee（DST-10、DST-11）”。代码里没有才算对；
 *               一旦实现了，检查会要求去掉这个标记，免得图里一直写着“规划中”
 * </pre>
 *
 * 规则只看名字，不看包：同名的两个类都算数。这是有意的取舍，图是给人看的，要求图和代码用同一个名字就够了。
 */
final class UmlModel {

    private static final Pattern HEADING = Pattern.compile("^#{2,4}\\s+(.+)$");
    private static final Pattern CLASS_OPEN = Pattern.compile("^class\\s+(\\w+)\\s*\\{\\s*$");
    private static final Pattern CLASS_ALONE = Pattern.compile("^class\\s+(\\w+)\\s*$");
    private static final Pattern METHOD = Pattern.compile("^[+\\-#~]?(\\w+)\\s*\\(");
    private static final Pattern ATTRIBUTE = Pattern.compile("^[+\\-#~]?(\\w+)");
    private static final Pattern PLANNED = Pattern.compile("^%%\\s*planned:\\s*(.+)$");
    private static final Pattern ENTITY = Pattern.compile("^%%\\s*entity:\\s*(.+)$");
    private static final Pattern CODE = Pattern.compile("^%%\\s*code:\\s*(.+)$");

    private UmlModel() {
    }

    record UmlClass(String name, List<String> methods, List<String> attributes, int line, String section) {}

    record Diagram(String section, List<UmlClass> classes, Set<String> planned, Map<String, String> entities, Map<String, String> aliases) {}

    /** 代码里的类型：名字 → 声明它的源文件内容（同名的可能有几个）。 */
    record CodeIndex(Map<String, List<String>> types) {

        boolean has(String name) {
            return types.containsKey(name);
        }

        boolean hasMember(String type, String member) {
            Pattern call = Pattern.compile("\\b" + Pattern.quote(member) + "\\s*\\(");
            return sources(type).stream().anyMatch(source -> call.matcher(source).find());
        }

        /** type 可以是 “外层.内层”：内层类型的源文件里还要声明外层类型。 */
        List<String> sources(String type) {
            int dot = type.lastIndexOf('.');
            if (dot < 0) {
                return types.getOrDefault(type, List.of());
            }
            String outer = type.substring(0, dot);
            String inner = type.substring(dot + 1);
            Pattern declaresOuter = Pattern.compile("\\b(?:class|record|interface|enum)\\s+" + Pattern.quote(outer) + "\\b");
            return types.getOrDefault(inner, List.of()).stream().filter(source -> declaresOuter.matcher(source).find()).toList();
        }

        static CodeIndex of(Map<String, String> files) {
            Pattern declaration = Pattern.compile("\\b(?:class|record|interface|enum)\\s+(\\w+)");
            Map<String, List<String>> types = new HashMap<>();
            files.values().forEach(source -> {
                Matcher matcher = declaration.matcher(source);
                while (matcher.find()) {
                    types.computeIfAbsent(matcher.group(1), key -> new ArrayList<>()).add(source);
                }
            });
            return new CodeIndex(types);
        }
    }

    /** 迁移脚本里的表：表名 → 列名。 */
    static Map<String, Set<String>> tables(List<String> migrations) {
        Map<String, Set<String>> tables = new HashMap<>();
        Pattern create = Pattern.compile("CREATE TABLE\\s+(\\w+)\\s*\\((.*?)\\)\\s*ENGINE", Pattern.DOTALL);
        Pattern column = Pattern.compile("^\\s*(\\w+)\\s+[A-Z]", Pattern.MULTILINE);
        Pattern alter = Pattern.compile("ALTER TABLE\\s+(\\w+)(.*?);", Pattern.DOTALL);
        Pattern added = Pattern.compile("ADD COLUMN\\s+(\\w+)");
        Set<String> keywords = Set.of("PRIMARY", "KEY", "UNIQUE", "CONSTRAINT", "INDEX", "FOREIGN");
        for (String sql : migrations) {
            Matcher matcher = create.matcher(sql);
            while (matcher.find()) {
                Set<String> columns = tables.computeIfAbsent(matcher.group(1), key -> new HashSet<>());
                Matcher columnMatcher = column.matcher(matcher.group(2));
                while (columnMatcher.find()) {
                    if (!keywords.contains(columnMatcher.group(1))) {
                        columns.add(columnMatcher.group(1));
                    }
                }
            }
            Matcher alterMatcher = alter.matcher(sql);
            while (alterMatcher.find()) {
                Set<String> columns = tables.computeIfAbsent(alterMatcher.group(1), key -> new HashSet<>());
                Matcher addMatcher = added.matcher(alterMatcher.group(2));
                while (addMatcher.find()) {
                    columns.add(addMatcher.group(1));
                }
            }
        }
        return tables;
    }

    static List<Diagram> parse(String markdown) {
        List<Diagram> diagrams = new ArrayList<>();
        String section = "";
        String[] lines = markdown.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            Matcher heading = HEADING.matcher(lines[i]);
            if (heading.matches()) {
                section = heading.group(1).strip();
                continue;
            }
            if (!lines[i].strip().equals("```mermaid") || i + 1 >= lines.length || !lines[i + 1].strip().equals("classDiagram")) {
                continue;
            }
            List<UmlClass> classes = new ArrayList<>();
            Set<String> planned = new LinkedHashSet<>();
            Map<String, String> entities = new LinkedHashMap<>();
            Map<String, String> aliases = new LinkedHashMap<>();
            int j = i + 2;
            while (j < lines.length && !lines[j].strip().equals("```")) {
                String line = lines[j].strip();
                Matcher open = CLASS_OPEN.matcher(line);
                Matcher alone = CLASS_ALONE.matcher(line);
                Matcher plannedMatcher = PLANNED.matcher(line);
                Matcher entityMatcher = ENTITY.matcher(line);
                Matcher codeMatcher = CODE.matcher(line);
                if (codeMatcher.matches()) {
                    for (String pair : names(codeMatcher.group(1))) {
                        String[] parts = pair.split("=");
                        aliases.put(parts[0].strip(), parts[1].strip());
                    }
                } else if (plannedMatcher.matches()) {
                    planned.addAll(names(plannedMatcher.group(1)));
                } else if (entityMatcher.matches()) {
                    for (String pair : names(entityMatcher.group(1))) {
                        String[] parts = pair.split("=");
                        entities.put(parts[0].strip(), parts.length > 1 ? parts[1].strip() : snake(parts[0].strip()));
                    }
                } else if (open.matches()) {
                    int start = j;
                    List<String> methods = new ArrayList<>();
                    List<String> attributes = new ArrayList<>();
                    j++;
                    while (j < lines.length && !lines[j].strip().equals("}")) {
                        String member = lines[j].strip();
                        if (!member.isEmpty() && !member.startsWith("<<") && !member.startsWith("%%")) {
                            Matcher method = METHOD.matcher(member);
                            Matcher attribute = ATTRIBUTE.matcher(member);
                            if (method.find()) {
                                methods.add(method.group(1));
                            } else if (attribute.find()) {
                                attributes.add(attribute.group(1));
                            }
                        }
                        j++;
                    }
                    classes.add(new UmlClass(open.group(1), methods, attributes, start + 1, section));
                } else if (alone.matches()) {
                    classes.add(new UmlClass(alone.group(1), List.of(), List.of(), j + 1, section));
                }
                j++;
            }
            diagrams.add(new Diagram(section, classes, planned, entities, aliases));
            i = j;
        }
        return diagrams;
    }

    /** 逗号或顿号分隔的名字，括号里的说明（功能编号）去掉。 */
    private static List<String> names(String text) {
        String cleaned = text.replaceAll("[（(][^）)]*[）)]", "");
        List<String> names = new ArrayList<>();
        for (String part : cleaned.split("[,，、]")) {
            if (!part.isBlank()) {
                names.add(part.strip());
            }
        }
        return names;
    }

    static String snake(String camel) {
        return camel.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase();
    }

    /** 全部问题，每条写明在文档第几行、哪一节、哪个类。 */
    static List<String> check(List<Diagram> diagrams, CodeIndex code, Map<String, Set<String>> tables) {
        List<String> problems = new ArrayList<>();
        for (Diagram diagram : diagrams) {
            for (UmlClass uml : diagram.classes()) {
                String where = "第 " + uml.line() + " 行（" + uml.section() + "）" + uml.name() + "：";
                if (diagram.planned().contains(uml.name())) {
                    if (code.has(uml.name())) {
                        problems.add(where + "代码里已经有这个类，去掉 planned 标记");
                    }
                    continue;
                }
                String table = diagram.entities().get(uml.name());
                if (table != null) {
                    Set<String> columns = tables.get(table);
                    if (columns == null) {
                        problems.add(where + "迁移脚本里没有表 " + table);
                        continue;
                    }
                    for (String attribute : uml.attributes()) {
                        if (!columns.contains(snake(attribute))) {
                            problems.add(where + "表 " + table + " 没有列 " + snake(attribute));
                        }
                    }
                    continue;
                }
                String type = diagram.aliases().getOrDefault(uml.name(), uml.name());
                if (code.sources(type).isEmpty()) {
                    problems.add(where + (type.equals(uml.name())
                            ? "代码里没有这个类；还没实现的写进 planned，持久化实体写进 entity，名字不同的写进 code"
                            : "代码里没有 " + type));
                    continue;
                }
                for (String method : uml.methods()) {
                    if (!code.hasMember(type, method)) {
                        problems.add(where + "代码里找不到方法 " + method + "()");
                    }
                }
            }
        }
        return problems;
    }
}
