package io.github.future0923.debug.tools.idea.utils

import com.intellij.openapi.util.IconLoader
import javax.swing.Icon

/**
 * DebugTools图标工具类
 */
object DebugToolsIcons {
    val DebugTools: Icon = IconLoader.getIcon("/icon/plugin_icon.svg", DebugToolsIcons::class.java)
    val DebugToolsMax: Icon = IconLoader.getIcon("/icon/plugin_icon_max.svg", DebugToolsIcons::class.java)
    val ExampleSimple: Icon = IconLoader.getIcon("/icon/example_simple.svg", DebugToolsIcons::class.java)
    val ExampleCurrent: Icon = IconLoader.getIcon("/icon/example_current.svg", DebugToolsIcons::class.java)
    val ExampleAll: Icon = IconLoader.getIcon("/icon/example_all.svg", DebugToolsIcons::class.java)
    val Add: Icon = IconLoader.getIcon("/icon/attach.svg", DebugToolsIcons::class.java)
    val Clear: Icon = IconLoader.getIcon("/icon/clear.svg", DebugToolsIcons::class.java)
    val Groovy: Icon = IconLoader.getIcon("/icon/groovy.svg", DebugToolsIcons::class.java)
    val Request: Icon = IconLoader.getIcon("/icon/request.svg", DebugToolsIcons::class.java)
    val Request_Full: Icon = IconLoader.getIcon("/icon/request_full.svg", DebugToolsIcons::class.java)
    val Connect: Icon = IconLoader.getIcon("/icon/connect.svg", DebugToolsIcons::class.java)
    val K8s: Icon = IconLoader.getIcon("/icon/k8s/k8s.svg", DebugToolsIcons::class.java)
    val Help: Icon = IconLoader.getIcon("/icon/help.svg", DebugToolsIcons::class.java)
    val JoinGroup: Icon = IconLoader.getIcon("/icon/join_group.svg", DebugToolsIcons::class.java)
    val Appreciation: Icon = IconLoader.getIcon("/icon/appreciation.svg", DebugToolsIcons::class.java)
    val TableConvertPair: Icon = IconLoader.getIcon("/icon/table_convert_pair.svg", DebugToolsIcons::class.java)
    val File: Icon = IconLoader.getIcon("/icon/file.svg", DebugToolsIcons::class.java)
    val Folder: Icon = IconLoader.getIcon("/icon/folder.svg", DebugToolsIcons::class.java)

    object K8sIcons {
        val Kubernetes: Icon = IconLoader.getIcon("/icon/k8s/k8s.svg", DebugToolsIcons::class.java)
        val Deployment: Icon = IconLoader.getIcon("/icon/k8s/deployment.svg", DebugToolsIcons::class.java)
        val Pod: Icon = IconLoader.getIcon("/icon/k8s/pod.svg", DebugToolsIcons::class.java)
        val Integrated: Icon = IconLoader.getIcon("/icon/k8s/integrated.svg", DebugToolsIcons::class.java)
    }

    object ToolWindow {
        val ConnectInfo: Icon = IconLoader.getIcon("/icon/tool/connect_info.svg", DebugToolsIcons::class.java)
        val Invoke: Icon = IconLoader.getIcon("/icon/tool/invoke.svg", DebugToolsIcons::class.java)
        val History: Icon = IconLoader.getIcon("/icon/tool/history.svg", DebugToolsIcons::class.java)
        val Setting: Icon = IconLoader.getIcon("/icon/tool/setting.svg", DebugToolsIcons::class.java)
        val Search: Icon = IconLoader.getIcon("/icon/tool/search.svg", DebugToolsIcons::class.java)
        val Database: Icon = IconLoader.getIcon("/icon/tool/database.svg", DebugToolsIcons::class.java)
    }

    object HttpMethod {
        val Delete: Icon = IconLoader.getIcon("/icon/request/delete.png", DebugToolsIcons::class.java)
        val Get: Icon = IconLoader.getIcon("/icon/request/get.png", DebugToolsIcons::class.java)
        val Head: Icon = IconLoader.getIcon("/icon/request/head.png", DebugToolsIcons::class.java)
        val Options: Icon = IconLoader.getIcon("/icon/request/options.png", DebugToolsIcons::class.java)
        val Patch: Icon = IconLoader.getIcon("/icon/request/patch.png", DebugToolsIcons::class.java)
        val Post: Icon = IconLoader.getIcon("/icon/request/post.png", DebugToolsIcons::class.java)
        val Put: Icon = IconLoader.getIcon("/icon/request/put.png", DebugToolsIcons::class.java)
        val Request: Icon = IconLoader.getIcon("/icon/request/request.png", DebugToolsIcons::class.java)
        val Trace: Icon = IconLoader.getIcon("/icon/request/trace.png", DebugToolsIcons::class.java)
        val Http: Icon = IconLoader.getIcon("/icon/request/http.svg", DebugToolsIcons::class.java)
    }

    object Hotswap {
        val Off: Icon = IconLoader.getIcon("/icon/hotswap/hotswap.svg", DebugToolsIcons::class.java)
        val Compile: Icon = IconLoader.getIcon("/icon/hotswap/compile.svg", DebugToolsIcons::class.java)
        val Publish: Icon = IconLoader.getIcon("/icon/hotswap/publish.svg", DebugToolsIcons::class.java)
        val Deploy: Icon = IconLoader.getIcon("/icon/hotswap/hot_deployment.svg", DebugToolsIcons::class.java)
        val RemoteCompiler: Icon = IconLoader.getIcon("/icon/hotswap/remote_compiler.svg", DebugToolsIcons::class.java)
        val Ignore: Icon = IconLoader.getIcon("/icon/hotswap/ignore.svg", DebugToolsIcons::class.java)
    }

    object Action {
        val Clear: Icon = IconLoader.getIcon("/icon/action/clear.svg", DebugToolsIcons::class.java)
        val Remove: Icon = IconLoader.getIcon("/icon/action/remove.svg", DebugToolsIcons::class.java)
        val Import: Icon = IconLoader.getIcon("/icon/action/import.svg", DebugToolsIcons::class.java)
        val Export: Icon = IconLoader.getIcon("/icon/action/export.svg", DebugToolsIcons::class.java)
        val SyncApplication: Icon = IconLoader.getIcon("/icon/action/sync_application.svg", DebugToolsIcons::class.java)
        val SyncProject: Icon = IconLoader.getIcon("/icon/action/sync_project.svg", DebugToolsIcons::class.java)
        val Pretty: Icon = IconLoader.getIcon("/icon/action/pretty.svg", DebugToolsIcons::class.java)
        val Compress: Icon = IconLoader.getIcon("/icon/action/compress.svg", DebugToolsIcons::class.java)
        val CopyCurl: Icon = IconLoader.getIcon("/icon/action/copy_curl.svg", DebugToolsIcons::class.java)
        val Disconnect: Icon = IconLoader.getIcon("/icon/action/disconnect.svg", DebugToolsIcons::class.java)
        val Convert: Icon = IconLoader.getIcon("/icon/action/convert.svg", DebugToolsIcons::class.java)
        val Dock: Icon = IconLoader.getIcon("/icon/action/dock.svg", DebugToolsIcons::class.java)
        val PopOut: Icon = IconLoader.getIcon("/icon/action/pop_out.svg", DebugToolsIcons::class.java)
    }

    object Trace {
        val Trace: Icon = IconLoader.getIcon("/icon/trace/trace.svg", DebugToolsIcons::class.java)
        val Time: Icon = IconLoader.getIcon("/icon/trace/time.svg", DebugToolsIcons::class.java)
        val MyBatis: Icon = IconLoader.getIcon("/icon/trace/mybatis.svg", DebugToolsIcons::class.java)
    }

    object Status {
        val Ok: Icon = IconLoader.getIcon("/icon/status/ok.svg", DebugToolsIcons::class.java)
        val Fail: Icon = IconLoader.getIcon("/icon/status/fail.svg", DebugToolsIcons::class.java)
        val Running: Icon = IconLoader.getIcon("/icon/status/running.svg", DebugToolsIcons::class.java)
    }
}
