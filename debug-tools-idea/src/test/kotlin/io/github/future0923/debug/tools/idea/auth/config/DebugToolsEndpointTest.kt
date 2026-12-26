package io.github.future0923.debug.tools.idea.auth.config

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Properties

class DebugToolsEndpointTest {

    @Test
    fun `normalizes base urls and joins paths`() {
        val endpoint = DebugToolsEndpoint.fromProperties(Properties().apply {
            setProperty("debugTools.env", "dev")
            setProperty("debugTools.apiBaseUrl", "http://localhost:8123/")
            setProperty("debugTools.webBaseUrl", "http://localhost:5173/")
        })

        assertEquals("dev", endpoint.env)
        assertEquals("http://localhost:8123/api/v1/idea/auth/token", endpoint.apiUrl("/api/v1/idea/auth/token"))
        assertEquals("http://localhost:5173/profile", endpoint.webUrl("profile"))
    }
}
