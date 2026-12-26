package io.github.future0923.debug.tools.idea.search.annotations

/**
 * 支持识别为 Spring Controller 的注解集合。
 */
enum class SpringControllerAnnotation(
    override val shortName: String,
    override val qualifiedName: String
) : PathMappingAnnotation {
    CONTROLLER("Controller", "org.springframework.stereotype.Controller"),
    FEIGN_CLIENT("FeignClient", "org.springframework.cloud.openfeign.FeignClient"),
    REST_CONTROLLER("RestController", "org.springframework.web.bind.annotation.RestController")
}
