package io.github.future0923.debug.tools.idea.search

import com.intellij.ide.util.gotoByName.CustomMatcherModel
import io.github.future0923.debug.tools.idea.search.beans.HttpUrlItem
import io.github.future0923.debug.tools.idea.search.enums.HttpMethod
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Test

class HttpUrlSearchIndexTest {

    @Test
    fun `search names include comments before choose by name filtering`() {
        val getRequest = item(HttpMethod.GET, "/patient", "查询患者")
        val postRequest = item(HttpMethod.POST, "/patient", "新增患者")

        val index = HttpUrlSearchIndex.create(mapOf("/patient" to arrayOf(getRequest, postRequest)))

        assertArrayEquals(arrayOf("/patient [查询患者]", "/patient [新增患者]"), index.names())
        assertSame(getRequest, index.items("/patient [查询患者]").single())
        assertSame(postRequest, index.items("/patient [新增患者]").single())
    }

    @Test
    fun `same searchable name keeps all request methods in one group`() {
        val getRequest = item(HttpMethod.GET, "/patient", "患者接口")
        val postRequest = item(HttpMethod.POST, "/patient", "患者接口")

        val index = HttpUrlSearchIndex.create(mapOf("/patient" to arrayOf(getRequest, postRequest)))

        assertArrayEquals(arrayOf("/patient [患者接口]"), index.names())
        assertArrayEquals(
            arrayOf<HttpUrlItem>(getRequest, postRequest),
            index.items("/patient [患者接口]"),
        )
    }

    @Test
    fun `model delegates first stage matching to idea`() {
        assertFalse(CustomMatcherModel::class.java.isAssignableFrom(HttpUrlFilteringGotoByModel::class.java))
    }

    private fun item(method: HttpMethod, path: String, comment: String): HttpUrlItem {
        return HttpUrlItem(null, method, path, null, null, null, comment)
    }
}
