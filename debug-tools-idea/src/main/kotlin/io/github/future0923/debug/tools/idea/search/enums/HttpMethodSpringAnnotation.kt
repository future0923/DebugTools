package io.github.future0923.debug.tools.idea.search.enums

/**
 * Spring Mapping 注解与 HTTP 方法的映射关系。
 */
enum class HttpMethodSpringAnnotation(
    val qualifiedName: String,
    val method: HttpMethod?
) {
    REQUEST_MAPPING("org.springframework.web.bind.annotation.RequestMapping", HttpMethod.REQUEST),
    GET_MAPPING("org.springframework.web.bind.annotation.GetMapping", HttpMethod.GET),
    POST_MAPPING("org.springframework.web.bind.annotation.PostMapping", HttpMethod.POST),
    PUT_MAPPING("org.springframework.web.bind.annotation.PutMapping", HttpMethod.PUT),
    DELETE_MAPPING("org.springframework.web.bind.annotation.DeleteMapping", HttpMethod.DELETE),
    PATCH_MAPPING("org.springframework.web.bind.annotation.PatchMapping", HttpMethod.PATCH),
    REQUEST_PARAM("org.springframework.web.bind.annotation.RequestParam", null),
    REQUEST_BODY("org.springframework.web.bind.annotation.RequestBody", null),
    PATH_VARIABLE("org.springframework.web.bind.annotation.PathVariable", null),
    REQUEST_HEADER("org.springframework.web.bind.annotation.RequestHeader", null);

    val shortName: String
        get() = qualifiedName.substring(qualifiedName.lastIndexOf(".") + 1)

    companion object {
        fun getByQualifiedName(qualifiedName: String?): HttpMethodSpringAnnotation? {
            return entries.firstOrNull { it.qualifiedName == qualifiedName }
        }

        fun getByShortName(requestMapping: String?): HttpMethodSpringAnnotation? {
            return entries.firstOrNull { requestMapping != null && it.qualifiedName.endsWith(requestMapping) }
        }
    }
}
