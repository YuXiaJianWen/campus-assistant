package com.campus.assistant.data.announce

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64

class AnnouncementTest {

    private val docJson = """
        {"version":1,"updatedAt":"2026-12-29 10:00","items":[
          {"id":"a1","title":"寒假安排","body":"1 月 10 日放假","time":"2026-12-29 10:00","level":"important","pinned":false,"expiresAt":0,"link":"https://github.com/YuXiaJianWen/campus-assistant"},
          {"id":"a2","title":"旧通知","body":"已过期","time":"2026-12-01 10:00","level":"info","pinned":true,"expiresAt":1000},
          {"id":"a3","title":"置顶","body":"内容","time":"","level":"warning","pinned":true,"expiresAt":0}
        ]}
    """.trimIndent()

    private fun doc(vararg items: Announcement) = AnnouncementDoc(
        version = 1,
        updatedAt = "2026-12-29 10:00",
        items = items.toList()
    )

    @Test
    fun parser_readsValidDocument() {
        val parsed = AnnouncementParser.parse(docJson)
        assertNotNull(parsed)
        assertEquals(3, parsed!!.items.size)
        assertEquals("寒假安排", parsed.items[0].title)
        assertEquals("important", parsed.items[0].level)
        assertEquals("https://github.com/YuXiaJianWen/campus-assistant", parsed.items[0].link)
    }

    @Test
    fun parser_rejectsWholeDocumentOnBadItem() {
        // 任一字段不合法整体拒绝（失败关闭）
        assertNull(AnnouncementParser.parse("""{"version":1,"items":[{"id":"a1","title":"ok","body":"ok"},{"id":"a2","title":"","body":"x"}]}"""))
        assertNull(AnnouncementParser.parse("""{"version":2,"items":[]}"""))
        assertNull(AnnouncementParser.parse("""{"version":1,"items":[{"id":"a1","title":"t","body":"b","level":"hack"}]}"""))
        assertNull(AnnouncementParser.parse("""{"version":1,"items":[{"id":"a1","title":"t","body":"b"},{"id":"a1","title":"t2","body":"b2"}]}"""))
        assertNull(AnnouncementParser.parse("not json"))
    }

    @Test
    fun parser_dropsDisallowedLinkButKeepsAnnouncement() {
        val parsed = AnnouncementParser.parse(
            """{"version":1,"items":[{"id":"a1","title":"t","body":"b","link":"http://evill.example/x"}]}"""
        )
        assertNotNull(parsed)
        assertNull(parsed!!.items[0].link)
    }

    @Test
    fun safeLink_onlyAllowsHttpsAndWhitelistedHosts() {
        assertEquals("https://github.com/a/b", AnnouncementRules.safeLink("https://github.com/a/b"))
        assertEquals("https://yuxiajianwen.github.io/x", AnnouncementRules.safeLink("https://yuxiajianwen.github.io/x"))
        assertNull(AnnouncementRules.safeLink("http://github.com/a/b"))
        assertNull(AnnouncementRules.safeLink("https://evil.com/a"))
        assertNull(AnnouncementRules.safeLink("javascript:alert(1)"))
        assertNull(AnnouncementRules.safeLink("https://github.com@evil.com/x"))
        assertNull(AnnouncementRules.safeLink("https://github.com/a b"))
        assertNull(AnnouncementRules.safeLink(null))
    }

    @Test
    fun isExpired_checksExpiresAt() {
        val item = Announcement(id = "a", title = "t", body = "b", expiresAt = 1000)
        assertFalse(AnnouncementRules.isExpired(item, 999))
        assertTrue(AnnouncementRules.isExpired(item, 1000))
        assertFalse(AnnouncementRules.isExpired(item.copy(expiresAt = 0), Long.MAX_VALUE))
    }

    @Test
    fun visible_filtersExpiredAndPinsFirst() {
        val now = 5000L
        val items = listOf(
            Announcement(id = "a", title = "t", body = "b", pinned = false),
            Announcement(id = "b", title = "t", body = "b", pinned = true),
            Announcement(id = "c", title = "t", body = "b", expiresAt = 4000)
        )
        val visible = AnnouncementRules.visible(items, now)
        assertEquals(listOf("b", "a"), visible.map { it.id })
    }

    @Test
    fun unread_returnsOnlyIdsNotRead() {
        val items = listOf(
            Announcement(id = "a", title = "t", body = "b"),
            Announcement(id = "b", title = "t", body = "b")
        )
        assertEquals(listOf("b"), AnnouncementRules.unread(items, setOf("a")).map { it.id })
        assertTrue(AnnouncementRules.unread(items, setOf("a", "b")).isEmpty())
    }

    @Test
    fun crypto_verifiesValidSignatureAndRejectsTampering() {
        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(2048)
        val pair = kpg.generateKeyPair()
        val pubPem = "-----BEGIN PUBLIC KEY-----\n" +
            Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(pair.public.encoded) +
            "\n-----END PUBLIC KEY-----\n"
        val content = docJson.toByteArray(Charsets.UTF_8)
        val signer = Signature.getInstance("SHA256withRSA")
        signer.initSign(pair.private)
        signer.update(content)
        val sig = Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(signer.sign())

        assertTrue(AnnouncementCrypto.verify(content, sig, pubPem))
        val tampered = docJson.replace("寒假安排", "寒假改期").toByteArray(Charsets.UTF_8)
        assertFalse(AnnouncementCrypto.verify(tampered, sig, pubPem))
        assertFalse(AnnouncementCrypto.verify(content, "not-a-signature", pubPem))
        assertFalse(AnnouncementCrypto.verify(ByteArray(0), sig, pubPem))
    }

    @Test
    fun crypto_rejectsSignatureFromAnotherKey() {
        fun keyPair(): Pair<java.security.KeyPair, String> {
            val kpg = KeyPairGenerator.getInstance("RSA")
            kpg.initialize(2048)
            val pair = kpg.generateKeyPair()
            val pubPem = "-----BEGIN PUBLIC KEY-----\n" +
                Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(pair.public.encoded) +
                "\n-----END PUBLIC KEY-----\n"
            return pair to pubPem
        }
        val (pairA, _) = keyPair()
        val (_, pubB) = keyPair()
        val content = "{\"version\":1,\"items\":[]}".toByteArray(Charsets.UTF_8)
        val signer = Signature.getInstance("SHA256withRSA")
        signer.initSign(pairA.private)
        signer.update(content)
        val sig = Base64.getEncoder().encodeToString(signer.sign())
        assertFalse(AnnouncementCrypto.verify(content, sig, pubB))
    }

    @Test
    fun crypto_rejectsOversizedDocument() {
        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(2048)
        val pair = kpg.generateKeyPair()
        val pubPem = "-----BEGIN PUBLIC KEY-----\n" +
            Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(pair.public.encoded) +
            "\n-----END PUBLIC KEY-----\n"
        val huge = ByteArray(AnnouncementRules.MAX_DOC_BYTES + 1) { 'a'.code.toByte() }
        assertFalse(AnnouncementCrypto.verify(huge, "AAAA", pubPem))
    }
}
