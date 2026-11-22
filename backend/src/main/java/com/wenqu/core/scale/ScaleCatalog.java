package com.wenqu.core.scale;

import java.util.Optional;

/** 编译器读取量表库的端口。core 包不依赖数据库，由外层实现。 */
@FunctionalInterface
public interface ScaleCatalog {

    ScaleCatalog EMPTY = (id, version) -> Optional.empty();

    Optional<ScaleDefinition> find(String id, String version);
}
