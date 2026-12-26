package io.github.future0923.debug.tools.idea.utils

import com.intellij.psi.PsiArrayType
import com.intellij.psi.CommonClassNames
import com.intellij.psi.PsiClassType
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiField
import com.intellij.psi.PsiParameterList
import com.intellij.psi.PsiType
import com.intellij.psi.PsiTypes
import com.intellij.psi.PsiWhiteSpace
import com.intellij.psi.impl.source.tree.LeafPsiElement
import com.intellij.psi.impl.source.tree.PsiErrorElementImpl
import io.github.future0923.debug.tools.base.hutool.core.date.DateUtil
import io.github.future0923.debug.tools.base.hutool.core.util.ClassUtil
import io.github.future0923.debug.tools.base.hutool.core.util.StrUtil
import io.github.future0923.debug.tools.base.hutool.json.JSONArray
import io.github.future0923.debug.tools.base.hutool.json.JSONConfig
import io.github.future0923.debug.tools.base.hutool.json.JSONNull
import io.github.future0923.debug.tools.base.hutool.json.JSONObject
import io.github.future0923.debug.tools.common.enums.RunContentType
import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils
import io.github.future0923.debug.tools.idea.setting.GenParamType
import java.io.File
import java.net.URI
import java.net.URL
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.Temporal
import java.util.Date
import java.util.Locale

/**
 * 根据 Java PSI 类型生成 DebugTools 参数协议 JSON。
 */
object DebugToolsJsonElementUtil {

    private const val MULTIPART_FILE_CLASS = "org.springframework.web.multipart.MultipartFile"

    /**
     * 将 Java 参数类型映射到 agent 可识别的 RunContentType。
     */
    fun getContentType(type: PsiType): String {
        if (isClassValueType(type)) return RunContentType.CLASS.type
        if (type.isAssignableFrom(PsiTypes.intType())) return RunContentType.SIMPLE.type
        if (type.isAssignableFrom(PsiTypes.longType())) return RunContentType.SIMPLE.type
        if (type.isAssignableFrom(PsiTypes.booleanType())) return RunContentType.SIMPLE.type
        if (type.isAssignableFrom(PsiTypes.byteType())) return RunContentType.SIMPLE.type
        if (type.isAssignableFrom(PsiTypes.charType())) return RunContentType.SIMPLE.type
        if (type.isAssignableFrom(PsiTypes.doubleType())) return RunContentType.SIMPLE.type
        if (type.isAssignableFrom(PsiTypes.floatType())) return RunContentType.SIMPLE.type
        if (type.isAssignableFrom(PsiTypes.shortType())) return RunContentType.SIMPLE.type
        if (type is PsiArrayType) {
            val componentType = type.componentType
            if (componentType is PsiClassType) {
                val componentClass = componentType.resolve()
                if (componentClass != null &&
                    MULTIPART_FILE_CLASS == componentClass.qualifiedName
                ) {
                    return RunContentType.FILE.type
                }
            }
            return RunContentType.JSON_ENTITY.type
        }
        if (type is PsiClassType) {
            val psiClass = type.resolve()
            if (psiClass != null) {
                if (CommonClassNames.JAVA_LANG_CLASS == psiClass.qualifiedName) return RunContentType.CLASS.type
                if (psiClass.isEnum) {
                    return RunContentType.ENUM.type
                } else {
                    if (psiClass.getAnnotation("org.springframework.stereotype.Service") != null) return RunContentType.BEAN.type
                    if (psiClass.getAnnotation("org.springframework.stereotype.Component") != null) return RunContentType.BEAN.type
                    if (psiClass.getAnnotation("org.springframework.stereotype.Controller") != null) return RunContentType.BEAN.type
                    if (psiClass.getAnnotation("org.springframework.stereotype.Repository") != null) return RunContentType.BEAN.type
                    if (psiClass.isInterface &&
                        psiClass.getAnnotation("java.lang.FunctionalInterface") != null
                    ) {
                        return RunContentType.LAMBDA.type
                    }
                    if (psiClass.isInterface &&
                        ("javax.servlet.http.HttpServletRequest" == psiClass.qualifiedName ||
                            "jakarta.servlet.http.HttpServletRequest" == psiClass.qualifiedName ||
                            "org.springframework.http.server.reactive.ServerHttpRequest" == psiClass.qualifiedName ||
                            "org.springframework.web.server.ServerWebExchange" == psiClass.qualifiedName)
                    ) {
                        return RunContentType.REQUEST.type
                    }
                    if (psiClass.isInterface &&
                        ("javax.servlet.http.HttpServletResponse" == psiClass.qualifiedName ||
                            "jakarta.servlet.http.HttpServletResponse" == psiClass.qualifiedName ||
                            "org.springframework.http.server.reactive.ServerHttpResponse" == psiClass.qualifiedName)
                    ) {
                        return RunContentType.RESPONSE.type
                    }
                    if (psiClass.isInterface &&
                        MULTIPART_FILE_CLASS == psiClass.qualifiedName
                    ) {
                        return RunContentType.FILE.type
                    }
                    try {
                        val aClass = Class.forName(psiClass.qualifiedName)
                        if (isSimpleValueType(aClass)) {
                            return RunContentType.SIMPLE.type
                        } else if (aClass.isAssignableFrom(File::class.java)) {
                            return RunContentType.FILE.type
                        } else if (aClass.isAssignableFrom(Class::class.java)) {
                            return RunContentType.CLASS.type
                        } else if (isCollType(aClass)) {
                            // 集合泛型为枚举时按 ENUM 协议处理，便于远端还原枚举参数。
                            val parameters = type.parameters
                            if (parameters.isNotEmpty()) {
                                val genericType = parameters[0]
                                if (genericType is PsiClassType) {
                                    val genericClass = genericType.resolve()
                                    if (genericClass != null && genericClass.isEnum) {
                                        return RunContentType.ENUM.type
                                    }
                                }
                            }
                        }
                    } catch (ignored: Exception) {
                    }
                    return RunContentType.JSON_ENTITY.type
                }
            }
            return RunContentType.JSON_ENTITY.type
        }
        return RunContentType.UNKNOWN.type
    }

    /**
     * 递归生成参数默认 JSON 内容。
     */
    fun toJson(type: PsiType, genParamType: GenParamType, deep: DeepHolder): Any? {
        if (isClassValueType(type)) return ""
        if (type.isAssignableFrom(PsiTypes.intType())) return 0
        if (type.isAssignableFrom(PsiTypes.longType())) return 0
        if (type.isAssignableFrom(PsiTypes.booleanType())) return false
        if (type.isAssignableFrom(PsiTypes.byteType())) return ""
        if (type.isAssignableFrom(PsiTypes.charType())) return ""
        if (type.isAssignableFrom(PsiTypes.doubleType())) return 0.00
        if (type.isAssignableFrom(PsiTypes.floatType())) return 0.0f
        if (type.isAssignableFrom(PsiTypes.shortType())) return 0
        if (type is PsiArrayType) {
            val componentType = type.componentType
            if (componentType is PsiClassType) {
                val componentClass = componentType.resolve()
                if (componentClass != null &&
                    MULTIPART_FILE_CLASS == componentClass.qualifiedName
                ) {
                    return JSONArray()
                }
            }
            val jsonElements = JSONArray()
            if (!deep.isMaxDeep) {
                jsonElements.add(toJson(componentType, genParamType, deep.increment()))
            }
            return jsonElements
        }
        if (type is PsiClassType) {
            val psiClass = type.resolve()
            if (psiClass != null) {
                if (CommonClassNames.JAVA_LANG_CLASS == psiClass.qualifiedName) return ""
                if (MULTIPART_FILE_CLASS == psiClass.qualifiedName) return ""
                if (psiClass.isEnum) {
                    val fields = psiClass.fields
                    return if (fields.isNotEmpty()) fields[0].name else ""
                } else {
                    try {
                        val aClass = Class.forName(psiClass.qualifiedName)
                        if (isSimpleValueType(aClass)) {
                            return if (aClass.isAssignableFrom(LocalDateTime::class.java) ||
                                aClass.isAssignableFrom(Date::class.java)
                            ) {
                                DateUtil.format(Date(), "yyyy-MM-dd HH:mm:ss")
                            } else if (aClass.isAssignableFrom(LocalDate::class.java)) {
                                DateUtil.format(Date(), "yyyy-MM-dd")
                            } else {
                                ""
                            }
                        }
                        if (aClass.isAssignableFrom(Class::class.java)) return ""
                        if (aClass.isAssignableFrom(File::class.java)) return ""
                        if (isCollType(aClass)) {
                            val jsonElements = JSONArray()
                            if (!deep.isMaxDeep) {
                                val increment = deep.increment()
                                type.parameters.map { psiType -> toJson(psiType, genParamType, increment) }
                                    .forEach(jsonElements::add)
                            }
                            return jsonElements
                        }
                        if (isMapType(aClass)) {
                            val jsonObject = DebugToolsJsonUtils.createJsonObject()
                            val parameters = type.parameters
                            if (parameters.size > 1 && !deep.isMaxDeep) {
                                val increment = deep.increment()
                                val key = toJson(parameters[0], genParamType, increment)
                                val value = toJson(parameters[1], genParamType, increment)
                                if (key != null) {
                                    jsonObject.set(key.toString(), value)
                                }
                            }
                            return jsonObject
                        }
                    } catch (ignored: Exception) {
                    }
                    if (psiClass.isInterface) {
                        return JSONNull.NULL
                    }
                    val jsonObject = DebugToolsJsonUtils.createJsonObject()
                    // SIMPLE 模式只生成对象壳，CURRENT/ALL 模式才继续展开字段。
                    if (GenParamType.SIMPLE == genParamType) {
                        return jsonObject
                    } else if (!deep.isMaxDeep) {
                        val fields: Array<PsiField> = when (genParamType) {
                            GenParamType.CURRENT -> psiClass.fields
                            GenParamType.ALL -> psiClass.allFields
                            GenParamType.SIMPLE -> psiClass.fields
                        }
                        val increment = deep.increment()
                        fields.forEach { field ->
                            if (!StrUtil.contains(field.text, " static ")) {
                                jsonObject.set(field.name, toJson(field.type, genParamType, increment))
                            }
                        }
                    }
                    return jsonObject
                }
            }
        }
        return JSONNull.NULL
    }

    /**
     * 生成最小参数 JSON 内容，主要用于简化模式。
     */
    fun toSimpleJson(type: PsiType): Any {
        if (type.isAssignableFrom(PsiTypes.intType())) return JSONNull.NULL
        if (type.isAssignableFrom(PsiTypes.longType())) return JSONNull.NULL
        if (type.isAssignableFrom(PsiTypes.booleanType())) return JSONNull.NULL
        if (type.isAssignableFrom(PsiTypes.byteType())) return JSONNull.NULL
        if (type.isAssignableFrom(PsiTypes.charType())) return JSONNull.NULL
        if (type.isAssignableFrom(PsiTypes.doubleType())) return JSONNull.NULL
        if (type.isAssignableFrom(PsiTypes.floatType())) return JSONNull.NULL
        if (type.isAssignableFrom(PsiTypes.shortType())) return JSONNull.NULL
        if (type is PsiArrayType) {
            val componentType = type.componentType
            if (componentType is PsiClassType) {
                val componentClass = componentType.resolve()
                if (componentClass != null &&
                    MULTIPART_FILE_CLASS == componentClass.qualifiedName
                ) {
                    return JSONArray()
                }
            }
            return JSONArray()
        }
        if (type is PsiClassType) {
            val psiClass = type.resolve()
            if (psiClass != null) {
                if (MULTIPART_FILE_CLASS == psiClass.qualifiedName) return ""
                if (psiClass.isEnum) {
                    return JSONNull.NULL
                } else {
                    try {
                        val aClass = Class.forName(psiClass.qualifiedName)
                        if (isSimpleValueType(aClass)) return JSONNull.NULL
                        if (isCollType(aClass)) return JSONArray()
                        if (isMapType(aClass)) return DebugToolsJsonUtils.createJsonObject()
                    } catch (ignored: Exception) {
                    }
                    if (psiClass.isInterface) {
                        return JSONNull.NULL
                    }
                    return DebugToolsJsonUtils.createJsonObject()
                }
            }
        }
        return JSONNull.NULL
    }

    fun isSimpleValueType(type: Class<*>): Boolean =
        Void::class.java != type &&
            Void.TYPE != type &&
            (ClassUtil.isBasicType(type) ||
                Enum::class.java.isAssignableFrom(type) ||
                CharSequence::class.java.isAssignableFrom(type) ||
                Number::class.java.isAssignableFrom(type) ||
                Date::class.java.isAssignableFrom(type) ||
                Temporal::class.java.isAssignableFrom(type) ||
                URI::class.java == type ||
                URL::class.java == type ||
                Locale::class.java == type)

    fun isCollType(type: Class<*>): Boolean = type.isArray || Collection::class.java.isAssignableFrom(type)

    fun isMapType(type: Class<*>): Boolean = Map::class.java.isAssignableFrom(type)

    /**
     * 生成完整参数 JSON 文本，调用方需确保不在 EDT 上做慢 PSI 计算。
     */
    fun getJsonText(psiParameterList: PsiParameterList?, genParamType: GenParamType): String =
        DebugToolsReadAction.compute {
            val jsonObject = toParamNameListNew(psiParameterList!!, genParamType)
            DebugToolsJsonUtils.toJsonPrettyStr(jsonObject)
        }

    /**
     * 将方法参数列表转换为 DebugTools 参数协议对象。
     */
    fun toParamNameListNew(parameterList: PsiParameterList, genParamType: GenParamType): JSONObject {
        val jsonObject = DebugToolsJsonUtils.createJsonObject()
        for (i in 0 until parameterList.parametersCount) {
            val parameter = requireNotNull(parameterList.getParameter(i))
            val key = parameter.name
            val type = parameter.type
            val argContent = DebugToolsJsonUtils.createJsonObject()
            val contentType = getContentType(type)
            argContent.set("type", contentType)
            if (RunContentType.BEAN.type != contentType) {
                argContent.set("content", toJson(type, genParamType, DeepHolder()))
            }
            jsonObject.set(key, argContent)
        }
        return jsonObject
    }

    /**
     * 生成只有类型和空 content 的参数 JSON 文本。
     */
    fun getSimpleText(parameterList: PsiParameterList?): String =
        DebugToolsReadAction.compute {
            val psiParameterList = parameterList!!
            val jsonConfig = JSONConfig.create()
            jsonConfig.setIgnoreNullValue(false)
            val jsonObject = JSONObject(jsonConfig)
            for (i in 0 until psiParameterList.parametersCount) {
                val parameter = psiParameterList.getParameter(i) ?: continue
                val argContent = JSONObject(jsonConfig)
                argContent.set("type", getContentType(parameter.type))
                argContent.set("content", toSimpleJson(parameter.type))
                jsonObject.set(parameter.name, argContent)
            }
            DebugToolsJsonUtils.toJsonPrettyStr(jsonObject)
        }

    /**
     * 判断类型是否是 Class 或 Class<?>，这类参数 content 需要填写类全限定名字符串。
     */
    fun isClassValueType(type: PsiType): Boolean {
        val classType = type as? PsiClassType
        val qualifiedName = classType?.resolve()?.qualifiedName
        if (qualifiedName == CommonClassNames.JAVA_LANG_CLASS) {
            return true
        }
        val rawTypeName = type.canonicalText.substringBefore("<")
        return rawTypeName == CommonClassNames.JAVA_LANG_CLASS || rawTypeName == "Class"
    }

    /**
     * 判断 PSI 位置是否处在 JSON key 上，兼容键名还未闭合或冒号未输入的场景。
     */
    fun isJsonKey(inputPsiElement: PsiElement?): Boolean {
        var psiElement = inputPsiElement ?: return false
        if (psiElement is LeafPsiElement && psiElement.parent != null) {
            psiElement = psiElement.parent
        }
        var nextSibling = psiElement.nextSibling
        while (nextSibling is PsiWhiteSpace) {
            nextSibling = nextSibling.nextSibling
        }
        val isJsonKey = nextSibling != null && nextSibling.text == ":"
        if (isJsonKey) {
            return true
        }
        if (nextSibling is PsiErrorElementImpl) {
            return nextSibling.errorDescription.contains("':' expected")
        }
        var psiElementParent = psiElement
        while (psiElementParent.parent != null) {
            psiElementParent = psiElementParent.parent
        }
        return isJsonKey(psiElementParent.text, psiElement.textOffset)
    }

    /**
     * 仅通过原始文本判断索引位置是否更像 JSON key。
     */
    fun isJsonKey(json: String?, index: Int): Boolean {
        if (json.isNullOrBlank()) {
            return false
        }
        if (index >= json.length) {
            return false
        }
        val colonIndex = json.lastIndexOf(':', index)
        val commaIndex = json.lastIndexOf(',', index)
        if (colonIndex < commaIndex && commaIndex < index) {
            return true
        }
        var preChar = '\u0000'
        for (i in index - 1 downTo 0) {
            val ch = json[i]
            if (!Character.isWhitespace(ch)) {
                preChar = ch
                break
            }
        }
        return 123.toChar() == preChar
    }

    /**
     * 限制对象字段展开深度，防止递归类型导致参数生成过深。
     */
    class DeepHolder {
        private var deep = 1

        val isMaxDeep: Boolean
            get() = deep >= 5

        fun increment(): DeepHolder {
            ++deep
            return this
        }
    }
}
