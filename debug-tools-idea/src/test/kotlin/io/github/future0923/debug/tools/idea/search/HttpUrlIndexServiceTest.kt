package io.github.future0923.debug.tools.idea.search

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.util.Disposer
import com.intellij.psi.PsiDocumentManager
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.util.concurrency.AppExecutorUtil
import io.github.future0923.debug.tools.idea.setting.DebugToolsGlobalSettingState
import org.jetbrains.concurrency.AsyncPromise
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** 校验项目代码变化后 URL 索引自动失效，并且搜索等待最新快照。 */
class HttpUrlIndexServiceTest : BasePlatformTestCase() {

    private var originalSearchLibrary = true

    override fun runInDispatchThread(): Boolean = false

    override fun setUp() {
        super.setUp()
        originalSearchLibrary = DebugToolsGlobalSettingState.getInstance().searchLibrary
        DebugToolsGlobalSettingState.getInstance().searchLibrary = false
        addSpringAnnotationStubs()
    }

    override fun tearDown() {
        try {
            DebugToolsGlobalSettingState.getInstance().searchLibrary = originalSearchLibrary
        } finally {
            super.tearDown()
        }
    }

    fun testRefreshesMappingAndCommentAfterPsiStructureChange() {
        val controller = myFixture.configureByText(
            "RefreshController.java",
            controllerSource("/old", "旧接口"),
        )
        val service = HttpUrlIndexService.getInstance(project)

        assertEquals(listOf("/old [旧接口]"), loadNames(service))

        val document = PsiDocumentManager.getInstance(project).getDocument(controller)!!
        ApplicationManager.getApplication().invokeAndWait {
            WriteCommandAction.runWriteCommandAction(project) {
                document.setText(controllerSource("/new", "新接口"))
                PsiDocumentManager.getInstance(project).commitDocument(document)
            }
        }

        assertEquals(listOf("/new [新接口]"), loadNames(service))
    }

    fun testRefreshesSearchNameAfterJavaDocChange() {
        val controller = myFixture.configureByText(
            "CommentController.java",
            controllerSource("/comment", "旧注释"),
        )
        val service = HttpUrlIndexService.getInstance(project)

        assertEquals(listOf("/comment [旧注释]"), loadNames(service))

        val document = PsiDocumentManager.getInstance(project).getDocument(controller)!!
        ApplicationManager.getApplication().invokeAndWait {
            WriteCommandAction.runWriteCommandAction(project) {
                document.setText(controllerSource("/comment", "新注释"))
                PsiDocumentManager.getInstance(project).commitDocument(document)
            }
        }

        assertEquals(listOf("/comment [新注释]"), loadNames(service))
    }

    fun testSearchLibrarySettingChangeInvalidatesSnapshot() {
        myFixture.configureByText(
            "SettingController.java",
            controllerSource("/setting", "配置接口"),
        )
        val service = HttpUrlIndexService.getInstance(project)

        assertEquals(listOf("/setting [配置接口]"), loadNames(service))

        DebugToolsGlobalSettingState.getInstance().searchLibrary = true

        assertEquals(listOf("/setting [配置接口]"), loadNames(service))
    }

    fun testPsiWriteDoesNotWaitForBlockedRefreshSubmission() {
        val controller = myFixture.configureByText(
            "DeadlockRefreshController.java",
            controllerSource("/before", "修改前"),
        )
        val document = PsiDocumentManager.getInstance(project).getDocument(controller)!!
        val submitEntered = CountDownLatch(1)
        val releaseSubmit = CountDownLatch(1)
        val service = HttpUrlIndexService(
            project,
            HttpUrlIndexRefreshSubmitter {
                submitEntered.countDown()
                check(releaseSubmit.await(30, TimeUnit.SECONDS)) { "refresh submission was not released" }
                completedPromise()
            },
        )
        val refreshExecutor = Executors.newSingleThreadExecutor()
        val writeExecutor = Executors.newSingleThreadExecutor()
        val refreshFuture = refreshExecutor.submit { service.warmUp() }
        var writeFuture: java.util.concurrent.Future<*>? = null

        try {
            assertTrue("refresh submission did not start", submitEntered.await(5, TimeUnit.SECONDS))

            writeFuture = writeExecutor.submit {
                ApplicationManager.getApplication().invokeAndWait {
                    WriteCommandAction.runWriteCommandAction(project) {
                        document.setText(controllerSource("/after", "修改后"))
                        PsiDocumentManager.getInstance(project).commitDocument(document)
                    }
                }
            }

            try {
                writeFuture.get(5, TimeUnit.SECONDS)
            } catch (error: java.util.concurrent.TimeoutException) {
                fail("PSI write waited for the refresh submitter, indicating lock inversion")
            }
        } finally {
            releaseSubmit.countDown()
            refreshFuture.get(10, TimeUnit.SECONDS)
            writeFuture?.get(10, TimeUnit.SECONDS)
            refreshExecutor.shutdownNow()
            writeExecutor.shutdownNow()
            Disposer.dispose(service)
        }
    }

    fun testConcurrentWarmUpsSubmitOnlyOneRefresh() {
        val submitCount = AtomicInteger()
        val submitEntered = CountDownLatch(1)
        val releaseSubmit = CountDownLatch(1)
        val service = HttpUrlIndexService(
            project,
            HttpUrlIndexRefreshSubmitter {
                submitCount.incrementAndGet()
                submitEntered.countDown()
                check(releaseSubmit.await(30, TimeUnit.SECONDS)) { "refresh submission was not released" }
                completedPromise()
            },
        )
        val executor = Executors.newFixedThreadPool(8)
        val start = CountDownLatch(1)
        val completed = CountDownLatch(8)
        val futures = (1..8).map {
            executor.submit {
                start.await()
                service.warmUp()
                completed.countDown()
            }
        }

        try {
            start.countDown()
            assertTrue("refresh submission did not start", submitEntered.await(5, TimeUnit.SECONDS))
            assertTrue(
                "concurrent warm-ups did not reuse the reserved refresh",
                awaitRemainingCount(completed, 1, 5, TimeUnit.SECONDS),
            )
            assertEquals("only the reservation owner may submit a scan", 1, submitCount.get())
        } finally {
            releaseSubmit.countDown()
            futures.forEach { future -> future.get(10, TimeUnit.SECONDS) }
            executor.shutdownNow()
            Disposer.dispose(service)
        }
    }

    private fun loadNames(service: HttpUrlIndexService): List<String> {
        val future = AppExecutorUtil.getAppExecutorService().submit(
            Callable { service.getIndex().names().toList() },
        )
        return future.get(30, TimeUnit.SECONDS)
    }

    private fun completedPromise(): AsyncPromise<HttpUrlSearchIndex> {
        return AsyncPromise<HttpUrlSearchIndex>().also { promise ->
            promise.setResult(HttpUrlSearchIndex.EMPTY)
        }
    }

    private fun awaitRemainingCount(
        latch: CountDownLatch,
        expected: Long,
        timeout: Long,
        unit: TimeUnit,
    ): Boolean {
        val deadline = System.nanoTime() + unit.toNanos(timeout)
        while (latch.count > expected && System.nanoTime() < deadline) {
            Thread.sleep(10)
        }
        return latch.count == expected
    }

    private fun addSpringAnnotationStubs() {
        myFixture.addFileToProject(
            "org/springframework/web/bind/annotation/RestController.java",
            """
                package org.springframework.web.bind.annotation;

                import java.lang.annotation.ElementType;
                import java.lang.annotation.Retention;
                import java.lang.annotation.RetentionPolicy;
                import java.lang.annotation.Target;

                @Target(ElementType.TYPE)
                @Retention(RetentionPolicy.RUNTIME)
                public @interface RestController {
                }
            """.trimIndent(),
        )
        myFixture.addFileToProject(
            "org/springframework/web/bind/annotation/GetMapping.java",
            """
                package org.springframework.web.bind.annotation;

                import java.lang.annotation.ElementType;
                import java.lang.annotation.Retention;
                import java.lang.annotation.RetentionPolicy;
                import java.lang.annotation.Target;

                @Target(ElementType.METHOD)
                @Retention(RetentionPolicy.RUNTIME)
                public @interface GetMapping {
                    String[] value() default {};
                    String[] path() default {};
                }
            """.trimIndent(),
        )
    }

    private fun controllerSource(path: String, comment: String): String {
        return """
            package demo;

            import org.springframework.web.bind.annotation.GetMapping;
            import org.springframework.web.bind.annotation.RestController;

            @RestController
            public class RefreshController {
                /** $comment */
                @GetMapping("$path")
                public void endpoint() {
                }
            }
        """.trimIndent()
    }
}
