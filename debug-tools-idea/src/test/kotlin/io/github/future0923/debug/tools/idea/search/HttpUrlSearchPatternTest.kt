package io.github.future0923.debug.tools.idea.search

import com.intellij.testFramework.LightPlatformTestCase
import io.github.future0923.debug.tools.idea.search.beans.HttpUrlItem
import io.github.future0923.debug.tools.idea.search.enums.HttpMethod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HttpUrlSearchPatternTest {

    @Test
    fun `parse separates http method prefix from path pattern`() {
        val parsed = HttpUrlSearchPattern.parse(null, "put /patient")

        assertEquals(HttpMethod.PUT, parsed.method)
        assertEquals("/patient", parsed.pathPattern)
    }

    @Test
    fun `parse keeps plain path search without method filter`() {
        val parsed = HttpUrlSearchPattern.parse(null, "/patient")

        assertEquals(null, parsed.method)
        assertEquals("/patient", parsed.pathPattern)
    }

    @Test
    fun `parse normalizes full url after method prefix`() {
        val parsed = HttpUrlSearchPattern.parse(null, "DELETE http://localhost:8080/patient?id=1")

        assertEquals(HttpMethod.DELETE, parsed.method)
        assertEquals("/patient", parsed.pathPattern)
    }

    @Test
    fun `matching pattern uses normalized path for choose by name`() {
        val pattern = HttpUrlSearchPattern.matchingPattern(null, "put http://localhost:8080/patient?id=1")

        assertEquals("/patient", pattern)
    }

    @Test
    fun `matches requires method when user enters method prefix`() {
        val parsed = HttpUrlSearchPattern.parse(null, "put /patient")

        assertTrue(parsed.matches(item(HttpMethod.PUT, "/patient")))
        assertFalse(parsed.matches(item(HttpMethod.GET, "/patient")))
    }

    @Test
    fun `matches keeps path only search compatible with all methods`() {
        val parsed = HttpUrlSearchPattern.parse(null, "/patient")

        assertTrue(parsed.matches(item(HttpMethod.PUT, "/patient")))
        assertTrue(parsed.matches(item(HttpMethod.GET, "/patient")))
    }

    private fun item(method: HttpMethod, path: String): HttpUrlItem {
        return HttpUrlItem(null, method, path, null, null, null, null)
    }
}

class HttpUrlSearchPatternProjectTest : LightPlatformTestCase() {

    fun testCurrentKeepsMethodFilterAfterPatternTransform() {
        val transformed = HttpUrlSearchPattern.matchingPattern(project, "put /patient")
        val current = HttpUrlSearchPattern.current(project, transformed)

        assertEquals("/patient", transformed)
        assertEquals(HttpMethod.PUT, current.method)
        assertEquals("/patient", current.pathPattern)
    }

    fun testPlainPathTransformClearsPreviousMethodFilter() {
        HttpUrlSearchPattern.matchingPattern(project, "put /patient")

        val transformed = HttpUrlSearchPattern.matchingPattern(project, "/patient")
        val current = HttpUrlSearchPattern.current(project, transformed)

        assertEquals("/patient", transformed)
        assertEquals(null, current.method)
        assertEquals("/patient", current.pathPattern)
        assertTrue(current.matches(item(HttpMethod.PUT, "/patient")))
        assertTrue(current.matches(item(HttpMethod.GET, "/patient")))
    }

    private fun item(method: HttpMethod, path: String): HttpUrlItem {
        return HttpUrlItem(null, method, path, null, null, null, null)
    }
}
