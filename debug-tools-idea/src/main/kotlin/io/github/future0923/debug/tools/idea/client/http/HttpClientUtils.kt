package io.github.future0923.debug.tools.idea.client.http

import com.intellij.openapi.project.Project
import io.github.future0923.debug.tools.base.hutool.http.HttpUtil
import io.github.future0923.debug.tools.base.hutool.json.JSONNull
import io.github.future0923.debug.tools.base.trace.MethodTreeNode
import io.github.future0923.debug.tools.common.dto.RunResultDTO
import io.github.future0923.debug.tools.common.enums.PrintResultType
import io.github.future0923.debug.tools.common.protocal.http.AllClassLoaderRes
import io.github.future0923.debug.tools.common.protocal.http.ClassLoaderHasClassReq
import io.github.future0923.debug.tools.common.protocal.http.ClassLoaderHasClassRes
import io.github.future0923.debug.tools.common.protocal.http.RunResultDetailReq
import io.github.future0923.debug.tools.common.protocal.http.RunResultTypeReq
import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils
import io.github.future0923.debug.tools.idea.state.ProjectState
import java.util.LinkedHashMap

/**
 * @author future0923
 */
object HttpClientUtils {

    private const val RESULT_TYPE_URI = "/result/type"

    private const val RESULT_DETAIL_URI = "/result/detail"

    private const val RESULT_TRACE_URI = "/result/trace"

    private const val ALL_CLASS_LOADER_URI = "/allClassLoader"

    private const val CLASS_LOADER_HAS_CLASS_URI = "/classLoader/hasClass"

    private const val GET_APPLICATION_NAME_URI = "/getApplicationName"

    private const val GET_PRINT_SQL_TYPE_URI = "/getPrintSqlType"

    private const val CHANGE_PRINT_SQL_TYPE_URI = "/changePrintSqlType"

    private const val SPRING_CONFIG_URI = "/spring/config"

    private const val TIMEOUT = 5000

    fun resultType(project: Project, connectionId: String, offsetPath: String?, printResultType: String): String {
        val req = RunResultTypeReq().apply {
            this.printResultType = printResultType
            this.offsetPath = offsetPath
        }
        return try {
            HttpUtil.post(ProjectState.getInstance(project).getUrl(connectionId, RESULT_TYPE_URI), DebugToolsJsonUtils.toJsonStr(req), TIMEOUT)
        } catch (e: Exception) {
            when (printResultType) {
                PrintResultType.TOSTRING.type -> e.message.orEmpty()
                PrintResultType.JSON.type -> "{\n    \"result\": \"${e.message}\"\n}"
                PrintResultType.DEBUG.type -> ""
                else -> ""
            }
        }
    }

    fun resultDetail(project: Project, connectionId: String, fieldOffset: String?): List<RunResultDTO> {
        val req = RunResultDetailReq().apply {
            offsetPath = fieldOffset
        }
        val body = HttpUtil.post(ProjectState.getInstance(project).getUrl(connectionId, RESULT_DETAIL_URI), DebugToolsJsonUtils.toJsonStr(req), TIMEOUT)
        return DebugToolsJsonUtils.toRunResultDTOList(body)
    }

    fun resultTrace(project: Project, connectionId: String, fieldOffset: String?): List<MethodTreeNode> {
        val req = RunResultDetailReq().apply {
            offsetPath = fieldOffset
        }
        val body = HttpUtil.post(ProjectState.getInstance(project).getUrl(connectionId, RESULT_TRACE_URI), DebugToolsJsonUtils.toJsonStr(req), TIMEOUT)
        return DebugToolsJsonUtils.toMethodTreeList(body)
    }

    fun allClassLoader(project: Project, connectionId: String): AllClassLoaderRes {
        val body = HttpUtil.get(ProjectState.getInstance(project).getUrl(connectionId, ALL_CLASS_LOADER_URI), TIMEOUT)
        return DebugToolsJsonUtils.toBean(body, AllClassLoaderRes::class.java)
    }

    fun classLoaderHasClass(project: Project, connectionId: String, className: String, classLoaderIdentity: String?): Boolean {
        val req = ClassLoaderHasClassReq().apply {
            this.className = className
            this.classLoaderIdentity = classLoaderIdentity
        }
        val body = HttpUtil.post(
            ProjectState.getInstance(project).getUrl(connectionId, CLASS_LOADER_HAS_CLASS_URI),
            DebugToolsJsonUtils.toJsonStr(req),
            TIMEOUT
        )
        return DebugToolsJsonUtils.toBean(body, ClassLoaderHasClassRes::class.java).isExists
    }

    fun getApplicationName(project: Project, host: String?, httpPort: Int?): String {
        return HttpUtil.get(ProjectState.getInstance(project).getUrl(host, httpPort, GET_APPLICATION_NAME_URI), TIMEOUT)
    }

    fun getPrintSqlType(project: Project, connectionId: String): String {
        return HttpUtil.get(ProjectState.getInstance(project).getUrl(connectionId, GET_PRINT_SQL_TYPE_URI), TIMEOUT)
    }

    fun changePrintSqlType(project: Project, connectionId: String, printSqlType: String): String {
        return HttpUtil.post(ProjectState.getInstance(project).getUrl(connectionId, CHANGE_PRINT_SQL_TYPE_URI), printSqlType, TIMEOUT)
    }

    fun springConfig(project: Project, connectionId: String, keys: Array<String>): Map<String, Any?> {
        val body = HttpUtil.post(
            ProjectState.getInstance(project).getUrl(connectionId, SPRING_CONFIG_URI),
            DebugToolsJsonUtils.toJsonStr(keys),
            TIMEOUT,
        )
        val jsonObject = DebugToolsJsonUtils.parseObj(body)
        val result = LinkedHashMap<String, Any?>()
        jsonObject.keys.forEach { key ->
            result[key] = jsonObject[key].takeUnless { it is JSONNull }
        }
        return result
    }
}
