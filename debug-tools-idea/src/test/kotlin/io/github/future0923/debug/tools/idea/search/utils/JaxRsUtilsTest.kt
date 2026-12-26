package io.github.future0923.debug.tools.idea.search.utils

import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase
import io.github.future0923.debug.tools.idea.search.beans.HttpUrlItem
import io.github.future0923.debug.tools.idea.search.enums.HttpMethod
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState

/**
 * 校验标准 JAX-RS 注解能够参与 HTTP URL 搜索。
 */
class JaxRsUtilsTest : LightJavaCodeInsightFixtureTestCase() {

    override fun getProjectDescriptor(): LightProjectDescriptor = JAVA_17

    private var originalSearchLibrary = true

    override fun setUp() {
        super.setUp()
        originalSearchLibrary = DebugToolsGlobalSettingState.getInstance().searchLibrary
        DebugToolsGlobalSettingState.getInstance().searchLibrary = false
    }

    override fun tearDown() {
        try {
            DebugToolsGlobalSettingState.getInstance().searchLibrary = originalSearchLibrary
        } finally {
            super.tearDown()
        }
    }

    fun testDiscoversJakartaGetAndPostEndpoints() {
        addJaxRsAnnotationStubs("jakarta")
        myFixture.addFileToProject(
            "demo/CatalogResource.java",
            """
                package demo;

                import jakarta.ws.rs.GET;
                import jakarta.ws.rs.POST;
                import jakarta.ws.rs.Path;

                @Path("/catalog")
                public class CatalogResource {
                    @GET
                    @Path("datasets/{id}")
                    public void getDataset() {
                    }

                    @POST
                    @Path("request")
                    public void request() {
                    }
                }
            """.trimIndent(),
        )

        val requests = invokeJaxRsSearch()

        assertRequest(requests, HttpMethod.GET, "/catalog/datasets/{id}", "CatalogResource", "getDataset")
        assertRequest(requests, HttpMethod.POST, "/catalog/request", "CatalogResource", "request")
        assertTrue(requests.all { it.ownerQualifiedName == "demo.CatalogResource" })
        assertEquals(2, requests.size)
    }

    fun testDiscoversEndpointDeclaredOnRootInterface() {
        addJaxRsAnnotationStubs("jakarta")
        myFixture.addFileToProject(
            "demo/IUserService.java",
            """
                package demo;

                import jakarta.ws.rs.POST;
                import jakarta.ws.rs.Path;

                @Path("user")
                public interface IUserService {
                    @POST
                    @Path("/add")
                    ApiResponse addUser(UserVO vo);
                }

                class ApiResponse {
                }

                class UserVO {
                }
            """.trimIndent(),
        )

        val requests = invokeJaxRsSearch()

        assertRequest(requests, HttpMethod.POST, "/user/add", "IUserService", "addUser")
        assertEquals(1, requests.size)
    }

    fun testPreservesDirectAndInheritedMethodDocComments() {
        addJaxRsAnnotationStubs("jakarta")
        myFixture.addFileToProject(
            "demo/DocumentedResource.java",
            """
                package demo;

                import jakarta.ws.rs.GET;
                import jakarta.ws.rs.Path;

                @Path("/docs")
                public class DocumentedResource {
                    /**
                     * jax-rs注释
                     * 第二行不应进入摘要
                     */
                    @GET
                    @Path("direct")
                    public void direct() {
                    }
                }
            """.trimIndent(),
        )
        myFixture.addFileToProject(
            "demo/DocumentedBaseResource.java",
            """
                package demo;

                import jakarta.ws.rs.GET;
                import jakarta.ws.rs.Path;

                public abstract class DocumentedBaseResource {
                    /**
                     * 父类方法注释
                     */
                    @GET
                    @Path("item")
                    public abstract void item();
                }
            """.trimIndent(),
        )
        myFixture.addFileToProject(
            "demo/InheritedDocumentedResource.java",
            """
                package demo;

                import jakarta.ws.rs.Path;

                @Path("/inherited-docs")
                public class InheritedDocumentedResource extends DocumentedBaseResource {
                }
            """.trimIndent(),
        )

        val requests = invokeJaxRsSearch()
        val direct = requests.single { it.path == "/docs/direct" }
        val inherited = requests.single { it.path == "/inherited-docs/item" }

        assertEquals("jax-rs注释", direct.comment)
        assertEquals("/docs/direct [jax-rs注释]", direct.name)
        assertEquals("父类方法注释", inherited.comment)
        assertEquals("/inherited-docs/item [父类方法注释]", inherited.name)
    }

    fun testSupportsJavaxAdditionalVerbsAndMethodWithoutPath() {
        addJaxRsAnnotationStubs("javax")
        myFixture.addFileToProject(
            "demo/LegacyResource.java",
            """
                package demo;

                import javax.ws.rs.HEAD;
                import javax.ws.rs.OPTIONS;
                import javax.ws.rs.PATCH;
                import javax.ws.rs.Path;

                @Path("legacy")
                public class LegacyResource {
                    @PATCH
                    @Path("/items/{id}")
                    public void patch() {
                    }

                    @HEAD
                    public void head() {
                    }

                    @OPTIONS
                    @Path("options")
                    public void options() {
                    }

                    @Path("locator")
                    public Object locate() {
                        return null;
                    }
                }
            """.trimIndent(),
        )

        val requests = invokeJaxRsSearch()

        assertRequest(requests, HttpMethod.PATCH, "/legacy/items/{id}", "LegacyResource", "patch")
        assertRequest(requests, HttpMethod.HEAD, "/legacy", "LegacyResource", "head")
        assertRequest(requests, HttpMethod.OPTIONS, "/legacy/options", "LegacyResource", "options")
        assertFalse(requests.any { it.methodName == "locate" })
        assertEquals(3, requests.size)
    }

    fun testResolvesEdcStyleParentMethodsAndConstantPaths() {
        addJaxRsAnnotationStubs("jakarta")
        myFixture.addFileToProject(
            "demo/DspPaths.java",
            """
                package demo;

                public final class DspPaths {
                    public static final String BASE_PATH = "/negotiations";
                    public static final String AGREEMENT = "/agreement";
                }
            """.trimIndent(),
        )
        myFixture.addFileToProject(
            "demo/BaseNegotiationResource.java",
            """
                package demo;

                import jakarta.ws.rs.GET;
                import jakarta.ws.rs.POST;
                import jakarta.ws.rs.Path;
                import static demo.DspPaths.AGREEMENT;

                public abstract class BaseNegotiationResource {
                    @GET
                    @Path("{id}")
                    public abstract void getNegotiation();

                    @POST
                    @Path("{id}" + AGREEMENT)
                    public abstract void createAgreement();
                }
            """.trimIndent(),
        )
        myFixture.addFileToProject(
            "demo/NegotiationResource.java",
            """
                package demo;

                import jakarta.ws.rs.Path;
                import static demo.DspPaths.BASE_PATH;

                @Path(BASE_PATH)
                public final class NegotiationResource extends BaseNegotiationResource {
                }
            """.trimIndent(),
        )

        val requests = invokeJaxRsSearch()

        assertRequest(
            requests,
            HttpMethod.GET,
            "/negotiations/{id}",
            "NegotiationResource",
            "getNegotiation",
            "BaseNegotiationResource",
        )
        assertRequest(
            requests,
            HttpMethod.POST,
            "/negotiations/{id}/agreement",
            "NegotiationResource",
            "createAgreement",
            "BaseNegotiationResource",
        )
        assertEquals(2, requests.size)
    }

    fun testInheritsInterfaceAnnotationsAndPrefersDirectOverrideAnnotations() {
        addJaxRsAnnotationStubs("jakarta")
        myFixture.addFileToProject(
            "demo/ContractApi.java",
            """
                package demo;

                import jakarta.ws.rs.GET;
                import jakarta.ws.rs.Path;

                public interface ContractApi {
                    @GET
                    @Path("contracts/{id}")
                    void getContract();
                }
            """.trimIndent(),
        )
        myFixture.addFileToProject(
            "demo/BaseOverrideResource.java",
            """
                package demo;

                import jakarta.ws.rs.GET;
                import jakarta.ws.rs.Path;

                public abstract class BaseOverrideResource {
                    @GET
                    @Path("parent")
                    public abstract void update();
                }
            """.trimIndent(),
        )
        myFixture.addFileToProject(
            "demo/CombinedResource.java",
            """
                package demo;

                import jakarta.ws.rs.POST;
                import jakarta.ws.rs.Path;

                @Path("/api")
                public class CombinedResource extends BaseOverrideResource implements ContractApi {
                    @Override
                    public void getContract() {
                    }

                    @Override
                    @POST
                    @Path("child")
                    public void update() {
                    }
                }
            """.trimIndent(),
        )

        val requests = invokeJaxRsSearch()

        assertRequest(
            requests,
            HttpMethod.GET,
            "/api/contracts/{id}",
            "CombinedResource",
            "getContract",
            "ContractApi",
        )
        assertRequest(requests, HttpMethod.POST, "/api/child", "CombinedResource", "update")
        assertFalse(
            requests.describe(),
            requests.any { it.path == "/api/parent" || it.method == HttpMethod.GET && it.methodName == "update" },
        )
        assertEquals(2, requests.size)
    }

    fun testKeepsSeparateConcreteRootsThatShareTheSameParentEndpoint() {
        addJaxRsAnnotationStubs("jakarta")
        myFixture.addFileToProject(
            "demo/SharedResource.java",
            """
                package demo;

                import jakarta.ws.rs.GET;
                import jakarta.ws.rs.Path;

                abstract class SharedResource {
                    @GET
                    @Path("items")
                    public abstract void items();
                }

                @Path("/shared")
                class FirstResource extends SharedResource {
                }

                @Path("/shared")
                class SecondResource extends SharedResource {
                }
            """.trimIndent(),
        )

        val requests = invokeJaxRsSearch()
            .filter { it.method == HttpMethod.GET && it.path == "/shared/items" }

        assertEquals(listOf("FirstResource", "SecondResource"), requests.mapNotNull(HttpUrlItem::className).sorted())
        assertEquals(
            listOf("demo.FirstResource", "demo.SecondResource"),
            requests.mapNotNull(HttpUrlItem::ownerQualifiedName).sorted(),
        )
        assertEquals(2, requests.size)
        assertTrue(requests.all { it.psiMethod?.containingClass?.name == "SharedResource" })
    }

    fun testKeepsOverloadedMethodsWithTheSameEndpoint() {
        addJaxRsAnnotationStubs("jakarta")
        myFixture.addFileToProject(
            "demo/OverloadedResource.java",
            """
                package demo;

                import jakarta.ws.rs.GET;
                import jakarta.ws.rs.Path;

                @Path("/overloads")
                public class OverloadedResource {
                    @GET
                    @Path("same")
                    public void find(String value) {
                    }

                    @GET
                    @Path("same")
                    public void find(int value) {
                    }
                }
            """.trimIndent(),
        )

        val requests = invokeJaxRsSearch()
            .filter { it.method == HttpMethod.GET && it.path == "/overloads/same" }

        assertEquals(2, requests.size)
        assertEquals(2, requests.map(HttpUrlItem::targetMethodIdentity).distinct().size)
    }

    fun testCustomAnnotationInJaxRsSubpackageDoesNotBlockInheritedMethodAnnotations() {
        addJaxRsAnnotationStubs("jakarta")
        myFixture.addFileToProject(
            "jakarta/ws/rs/custom/Audit.java",
            """
                package jakarta.ws.rs.custom;

                import java.lang.annotation.ElementType;
                import java.lang.annotation.Target;

                @Target(ElementType.METHOD)
                public @interface Audit {
                }
            """.trimIndent(),
        )
        myFixture.addFileToProject(
            "demo/AuditedApi.java",
            """
                package demo;

                import jakarta.ws.rs.GET;
                import jakarta.ws.rs.Path;

                public interface AuditedApi {
                    @GET
                    @Path("items/{id}")
                    void item();
                }
            """.trimIndent(),
        )
        myFixture.addFileToProject(
            "demo/AuditedResource.java",
            """
                package demo;

                import jakarta.ws.rs.Path;
                import jakarta.ws.rs.custom.Audit;

                @Path("/audited")
                public class AuditedResource implements AuditedApi {
                    @Override
                    @Audit
                    public void item() {
                    }
                }
            """.trimIndent(),
        )

        val requests = invokeJaxRsSearch()

        assertRequest(
            requests,
            HttpMethod.GET,
            "/audited/items/{id}",
            "AuditedResource",
            "item",
            "AuditedApi",
        )
        assertEquals(1, requests.size)
    }

    fun testStandardMethodAnnotationOnOverrideBlocksInheritedEndpoint() {
        addJaxRsAnnotationStubs("jakarta")
        myFixture.addFileToProject(
            "demo/QueryApi.java",
            """
                package demo;

                import jakarta.ws.rs.GET;
                import jakarta.ws.rs.Path;

                public interface QueryApi {
                    @GET
                    @Path("items")
                    void items();
                }
            """.trimIndent(),
        )
        myFixture.addFileToProject(
            "demo/QueryResource.java",
            """
                package demo;

                import jakarta.ws.rs.Path;
                import jakarta.ws.rs.QueryParam;

                @Path("/query")
                public class QueryResource implements QueryApi {
                    @Override
                    @QueryParam("filter")
                    public void items() {
                    }
                }
            """.trimIndent(),
        )

        val requests = invokeJaxRsSearch()

        assertFalse(requests.describe(), requests.any { it.className == "QueryResource" })
        assertTrue(requests.isEmpty())
    }

    fun testExcludesAbstractRootsAndUnresolvedPathsAndNormalizesSlashes() {
        addJaxRsAnnotationStubs("jakarta")
        myFixture.addFileToProject(
            "demo/AbstractResource.java",
            """
                package demo;

                import jakarta.ws.rs.GET;
                import jakarta.ws.rs.Path;

                @Path("/abstract")
                public abstract class AbstractResource {
                    @GET
                    public abstract void ignored();
                }
            """.trimIndent(),
        )
        myFixture.addFileToProject(
            "demo/PathResource.java",
            """
                package demo;

                import jakarta.ws.rs.GET;
                import jakarta.ws.rs.Path;

                @Path("/api/")
                public class PathResource {
                    private static String RUNTIME_PATH = "runtime";

                    @GET
                    @Path("/items//{id}")
                    public void item() {
                    }

                    @GET
                    @Path(RUNTIME_PATH)
                    public void unresolved() {
                    }
                }
            """.trimIndent(),
        )
        myFixture.addFileToProject(
            "demo/UnresolvedRoot.java",
            """
                package demo;

                import jakarta.ws.rs.GET;
                import jakarta.ws.rs.Path;

                @Path(UnresolvedRoot.RUNTIME_PATH)
                public class UnresolvedRoot {
                    private static String RUNTIME_PATH = "runtime-root";

                    @GET
                    public void unresolvedRoot() {
                    }
                }
            """.trimIndent(),
        )

        val requests = invokeJaxRsSearch()

        assertRequest(requests, HttpMethod.GET, "/api/items/{id}", "PathResource", "item")
        assertFalse(requests.any { it.className == "AbstractResource" })
        assertFalse(requests.any { it.methodName == "unresolved" || it.className == "UnresolvedRoot" })
        assertEquals(1, requests.size)
    }

    fun testAggregatesSpringAndJaxRsWithoutDuplicates() {
        addJaxRsAnnotationStubs("jakarta")
        addSpringAnnotationStubs()
        myFixture.addFileToProject(
            "demo/MixedResources.java",
            """
                package demo;

                @jakarta.ws.rs.Path("/mixed")
                @org.springframework.web.bind.annotation.RequestMapping("/mixed")
                @org.springframework.web.bind.annotation.RestController
                class MixedResource {
                    @jakarta.ws.rs.GET
                    @jakarta.ws.rs.Path("items")
                    @org.springframework.web.bind.annotation.GetMapping("items")
                    public void items() {
                    }
                }
            """.trimIndent(),
        )

        val springRequests = SpringUtils.getSpringRequestByModule(project, module)
        val jaxRsRequests = JaxRsUtils.getJaxRsRequestByModule(project, module)
        val requests = HttpUrlUtils.getModuleAllRequests(project, module)

        assertEquals(1, springRequests.count { it.method == HttpMethod.GET && it.path == "/mixed/items" })
        assertEquals(1, jaxRsRequests.count { it.method == HttpMethod.GET && it.path == "/mixed/items" })
        assertEquals(1, requests.count { it.method == HttpMethod.GET && it.path == "/mixed/items" })
    }

    private fun invokeJaxRsSearch(): List<HttpUrlItem> {
        return JaxRsUtils.getJaxRsRequestByModule(project, module)
    }

    private fun assertRequest(
        requests: List<HttpUrlItem>,
        method: HttpMethod,
        path: String,
        className: String,
        methodName: String,
        declaringClassName: String = className,
    ) {
        val request = requests.singleOrNull { it.method == method && it.path == path }
        assertNotNull("Missing $method $path; actual=${requests.describe()}", request)
        assertEquals(className, request?.className)
        assertEquals(methodName, request?.methodName)
        assertEquals(module.name, request?.moduleName)
        assertEquals(methodName, request?.psiMethod?.name)
        assertEquals(declaringClassName, request?.psiMethod?.containingClass?.name)
    }

    private fun List<HttpUrlItem>.describe(): String {
        return joinToString { item ->
            "${item.method} ${item.path} ${item.className}#${item.methodName}" +
                "(${item.psiMethod?.containingClass?.name})"
        }
    }

    /** 提供解析测试所需的最小 JAX-RS 类型，不引入运行时依赖。 */
    private fun addJaxRsAnnotationStubs(namespace: String) {
        val packagePath = namespace.replace('.', '/') + "/ws/rs"
        val packageName = "$namespace.ws.rs"
        myFixture.addFileToProject(
            "$packagePath/Path.java",
            """
                package $packageName;

                import java.lang.annotation.ElementType;
                import java.lang.annotation.Retention;
                import java.lang.annotation.RetentionPolicy;
                import java.lang.annotation.Target;

                @Target({ElementType.TYPE, ElementType.METHOD})
                @Retention(RetentionPolicy.RUNTIME)
                public @interface Path {
                    String value();
                }
            """.trimIndent(),
        )
        listOf("GET", "POST", "PUT", "DELETE", "PATCH", "HEAD", "OPTIONS").forEach { verb ->
            myFixture.addFileToProject(
                "$packagePath/$verb.java",
                """
                    package $packageName;

                    import java.lang.annotation.ElementType;
                    import java.lang.annotation.Retention;
                    import java.lang.annotation.RetentionPolicy;
                    import java.lang.annotation.Target;

                    @Target(ElementType.METHOD)
                    @Retention(RetentionPolicy.RUNTIME)
                    public @interface $verb {
                    }
                """.trimIndent(),
            )
        }
        myFixture.addFileToProject(
            "$packagePath/QueryParam.java",
            """
                package $packageName;

                import java.lang.annotation.ElementType;
                import java.lang.annotation.Target;

                @Target(ElementType.METHOD)
                public @interface QueryParam {
                    String value();
                }
            """.trimIndent(),
        )
    }

    private fun addSpringAnnotationStubs() {
        myFixture.addFileToProject(
            "org/springframework/web/bind/annotation/RestController.java",
            """
                package org.springframework.web.bind.annotation;

                public @interface RestController {
                }
            """.trimIndent(),
        )
        myFixture.addFileToProject(
            "org/springframework/web/bind/annotation/RequestMapping.java",
            """
                package org.springframework.web.bind.annotation;

                public @interface RequestMapping {
                    String[] value() default {};
                    String[] path() default {};
                }
            """.trimIndent(),
        )
        myFixture.addFileToProject(
            "org/springframework/web/bind/annotation/GetMapping.java",
            """
                package org.springframework.web.bind.annotation;

                public @interface GetMapping {
                    String[] value() default {};
                    String[] path() default {};
                }
            """.trimIndent(),
        )
    }
}
