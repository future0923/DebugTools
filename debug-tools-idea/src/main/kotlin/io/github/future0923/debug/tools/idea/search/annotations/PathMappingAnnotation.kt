package io.github.future0923.debug.tools.idea.search.annotations

/**
 * Spring Mapping 注解元数据的统一接口。
 */
interface PathMappingAnnotation {
    val qualifiedName: String
    val shortName: String
}
