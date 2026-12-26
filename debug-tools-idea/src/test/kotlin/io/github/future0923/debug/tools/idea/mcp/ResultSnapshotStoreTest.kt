package io.github.future0923.debug.tools.idea.mcp

import io.github.future0923.debug.tools.idea.mcp.tools.resultsnapshots.ResultSnapshotStore
import org.junit.Assert.*
import org.junit.Test

/** 回归比较必须冻结旧值、保留 null/缺失差异，并精确忽略动态字段。 */
class ResultSnapshotStoreTest {
    @Test fun `captures values instead of retaining mutable result references`() {
        val store=ResultSnapshotStore()
        val mutable=mutableMapOf("value" to 1,"timestamp" to 10)
        val before=store.capture("agent","before",mutable,false)["snapshotId"] as String
        mutable["value"]=2; mutable["timestamp"]=11
        val after=store.capture("agent","after",mutable,false)["snapshotId"] as String
        val result=store.compare(before,after,listOf("/timestamp"),false)
        val changes=result["changes"] as List<*>
        assertEquals(1,changes.size);assertEquals("/value",(changes.single() as Map<*,*>)["path"])
        assertEquals(false,result["equalWithinCapturedData"])
        store.dispose()
    }
    @Test fun `null differs from missing and pointer escapes are respected`() {
        val result=ResultSnapshotStore.diff(mapOf("a/b" to 1,"nullable" to null),mapOf("a/b" to 2),listOf("/a~1b"))
        val changes=result["changes"] as List<*>
        assertEquals(1,changes.size);assertEquals("REMOVED",(changes.single() as Map<*,*>)["kind"])
        assertEquals("/nullable",(changes.single() as Map<*,*>)["path"])
    }
    @Test fun `cross-target comparisons require explicit choice and changes are bounded`() {
        val store=ResultSnapshotStore()
        val first=store.capture("one",null,1,false)["snapshotId"] as String
        val second=store.capture("two",null,2,false)["snapshotId"] as String
        assertThrows(IllegalArgumentException::class.java) { store.compare(first,second,emptyList(),false) }
        val result=ResultSnapshotStore.diff(List(300){0},List(300){1},emptyList())
        assertEquals(200,(result["changes"] as List<*>).size);assertEquals(true,result["differencesTruncated"])
        store.dispose()
    }
}
