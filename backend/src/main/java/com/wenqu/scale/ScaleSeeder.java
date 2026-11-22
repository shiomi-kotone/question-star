package com.wenqu.scale;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/** 启动时把 data/scales 下的量表导入数据库（SCL-03）。文件是唯一数据源，重复导入会整体替换。 */
@Component
public class ScaleSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(ScaleSeeder.class);

    private final ScaleLibraryService library;
    private final Path root;

    public ScaleSeeder(ScaleLibraryService library, @Value("${wenqu.scales.dir:../data/scales}") String root) {
        this.library = library;
        this.root = Path.of(root);
    }

    @Override
    public void run(ApplicationArguments args) {
        int imported = 0;
        for (Path folder : List.of(root.resolve("public"), root.resolve("restricted"))) {
            for (Path file : jsonFiles(folder)) {
                try {
                    library.importScale(Files.readString(file, StandardCharsets.UTF_8));
                    imported++;
                } catch (IOException | RuntimeException e) {
                    log.warn("导入量表失败：{}（{}）", file, e.getMessage());
                }
            }
        }
        log.info("量表库已更新，共 {} 份", imported);
    }

    private static List<Path> jsonFiles(Path folder) {
        if (!Files.isDirectory(folder)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(folder)) {
            return files.filter(file -> file.toString().endsWith(".json")).sorted().toList();
        } catch (IOException e) {
            log.warn("读取量表目录失败：{}", folder, e);
            return List.of();
        }
    }
}
