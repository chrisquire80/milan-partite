package it.milanpartite.next

import org.junit.Assert.*
import org.junit.Test

class TelegramQueueTest {
    private val now=1_800_000_000_000L
    @Test fun failedSendRetainsHeadAndRestartPreservesOrder(){
        val q=TelegramQueue.append(emptyList(),listOf("goal 1","goal 2","final"),now)
        val failed=TelegramQueue.resolve(q,q[0].id,false,now+1000)
        val restored=TelegramQueue.decode(TelegramQueue.encode(failed))
        assertEquals(q.map{it.id},restored.map{it.id})
        assertEquals(listOf("goal 1","goal 2","final"),restored.map{it.text})
        assertEquals(1,restored[0].attempts)
        val sent=TelegramQueue.resolve(restored,restored[0].id,true,now+2000)
        assertEquals(listOf("goal 2","final"),sent.map{it.text})
        assertEquals(sent,TelegramQueue.resolve(sent,restored[0].id,true,now+2000))
    }
    @Test fun expiredAndExhaustedAlertsDoNotReplay(){
        val q=TelegramQueue.append(emptyList(),listOf("goal"),now)
        assertTrue(TelegramQueue.prune(q,now+TelegramQueue.TTL_MS).isEmpty())
        var failed=q
        repeat(TelegramQueue.MAX_ATTEMPTS){failed=TelegramQueue.resolve(failed,q[0].id,false,now)}
        assertTrue(failed.isEmpty())
    }
    @Test fun queueSizeBoundedAndIdsDistinct(){
        val q=TelegramQueue.append(emptyList(),List(100){"goal"},now)
        assertEquals(TelegramQueue.MAX_PENDING,q.size)
        assertEquals(q.size,q.map{it.id}.distinct().size)
        assertEquals(emptyList<TelegramAlert>(),TelegramQueue.decode("corrupt"))
    }
}
