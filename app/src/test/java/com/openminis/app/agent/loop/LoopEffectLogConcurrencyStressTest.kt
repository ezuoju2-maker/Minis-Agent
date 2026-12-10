package com.openminis.app.agent.loop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.Random
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * The dispatcher runs tool slots concurrently. Every mutating method on the
 * effect log is synchronised, but "synchronised" is a claim, not evidence: this
 * hammers one instance from eight threads and checks that the final history is
 * one that some sequential order could have produced.
 */
class LoopEffectLogConcurrencyStressTest {

    @Test
    fun `100000 concurrent operations keep a linearizable effect history`() {
        val log = LoopEffectLog()
        val threads = 8
        val perThread = 12_500
        val total = threads * perThread
        val pool = Executors.newFixedThreadPool(threads)
        val start = CountDownLatch(1)
        val done = CountDownLatch(threads)
        val operations = AtomicInteger(0)
        val begun = AtomicInteger(0)
        val rejected = AtomicInteger(0)
        val errors = Collections.synchronizedList(mutableListOf<Throwable>())
        val hotIds = List(64) { "hot-$it" }

        repeat(threads) { worker ->
            pool.execute {
                try {
                    start.await()
                    val rnd = Random(20261210L + worker)
                    repeat(perThread) { i ->
                        operations.incrementAndGet()
                        val id = if (i % 97 == 0) {
                            hotIds[rnd.nextInt(hotIds.size)]
                        } else {
                            "w${worker}-op$i"
                        }
                        when (rnd.nextInt(6)) {
                            0 -> if (log.begin(id, "tool", rnd.nextBoolean())) {
                                begun.incrementAndGet()
                            } else {
                                rejected.incrementAndGet()
                            }
                            1 -> log.markRunning(id)
                            2 -> log.seal(id, "digest-$i")
                            3 -> log.markUnknown(id)
                            4 -> log.snapshot()
                            else -> log.residualTools()
                        }
                    }
                } catch (x: Throwable) {
                    errors.add(x)
                } finally {
                    done.countDown()
                }
            }
        }

        start.countDown()
        assertTrue("workers did not finish", done.await(180, TimeUnit.SECONDS))
        pool.shutdownNow()
        assertTrue("worker errors: ${errors.firstOrNull()}", errors.isEmpty())

        assertEquals(total, operations.get())
        val before = log.snapshot()
        assertEquals("one effect per successful begin", begun.get(), before.size)
        assertEquals("ids are unique", before.size, before.map { it.id }.toSet().size)
        assertTrue("duplicate begins were exercised", rejected.get() > 0)
        for (e in before) {
            if (e.state == LoopEffectLog.EffectState.SEALED) assertNotNull(e.resultDigest)
            if (e.state == LoopEffectLog.EffectState.UNKNOWN) assertNull(e.resultDigest)
        }

        val cancel = log.cancel()
        assertEquals(0, cancel.residual)
        assertFalse(cancel.replayAllowed)
        assertEquals(0, log.residualTools())
        val after = log.snapshot()
        assertEquals(before.size, after.size)
        for (e in after) {
            assertTrue(
                "unsealed effect survived cancel: ${e.id}",
                e.state == LoopEffectLog.EffectState.SEALED ||
                    e.state == LoopEffectLog.EffectState.UNKNOWN,
            )
            if (e.state == LoopEffectLog.EffectState.SEALED) assertNotNull(e.resultDigest)
            if (e.state == LoopEffectLog.EffectState.UNKNOWN) assertNull(e.resultDigest)
        }

        val resume = log.resume()
        assertTrue(resume.reusable.all { it.state == LoopEffectLog.EffectState.SEALED })
        assertTrue(resume.unknown.all { it.state == LoopEffectLog.EffectState.UNKNOWN })
        assertFalse(resume.replayAllowed)
        assertEquals(after.size, resume.reusable.size + resume.unknown.size)
    }
}
