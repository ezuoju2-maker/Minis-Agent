package com.openminis.app.data

import com.openminis.app.BuildConfig
import com.openminis.app.ProductionSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 自更新指向哪个仓库，决定用户能不能装上更新。这里锁三件事：
 * 1. 发布仓库是本项目自己的，不是上游；
 * 2. 发布页链接由同一个常量拼出来，不会再出现"检查 A 仓库、打开 B 仓库"；
 * 3. 代码里没有残留硬编码的上游 release 地址。
 */
class UpdateSourceTest {

    @Test
    fun `self update points at this repository`() {
        assertEquals("ezuoju2-maker/Minis-Agent", BuildConfig.RELEASE_REPO)
    }

    @Test
    fun `the releases page follows the configured repository`() {
        assertTrue(UpdateChecker.RELEASES_URL.endsWith("/${BuildConfig.RELEASE_REPO}/releases"))
    }

    @Test
    fun `no hardcoded upstream release url is left in the update path`() {
        val source = ProductionSources.read("data/UpdateChecker.kt")
        assertFalse(source.contains("const val RELEASES_URL: String = \"https://github.com/OpenMinis"))
        assertFalse(source.contains("repos/OpenMinis/OpenMinis"))
    }

    @Test
    fun `signer digests are stable and order independent`() {
        val a = byteArrayOf(1, 2, 3)
        val b = byteArrayOf(9, 9)
        val one = UpdateChecker.signerDigests(listOf(a))
        assertEquals(one, UpdateChecker.signerDigests(listOf(a)))
        // 同一组证书换个顺序仍是同一组签名者。
        assertEquals(UpdateChecker.signerDigests(listOf(a, b)), UpdateChecker.signerDigests(listOf(b, a)))
        // 不同证书必然不同指纹。
        assertNotEquals(UpdateChecker.signerDigests(listOf(a)), UpdateChecker.signerDigests(listOf(b)))
        assertEquals(64, one.first().length)
    }
}
