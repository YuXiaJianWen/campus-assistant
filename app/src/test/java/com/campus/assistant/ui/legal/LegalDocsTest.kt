package com.campus.assistant.ui.legal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LegalDocsTest {

    @Test
    fun userAgreementHasAllNineSectionsAndKeyClauses() {
        val doc = LegalDocs.userAgreement
        assertEquals(9, doc.sections.size)
        assertTrue(doc.title.contains(LegalInfo.APP_NAME))
        assertTrue(doc.meta.contains(LegalInfo.DEVELOPER))
        assertTrue(doc.meta.contains(LegalInfo.LEGAL_VERSION))
        assertTrue(doc.sections.first().heading.contains("应用性质"))

        val all = doc.intro + doc.sections.flatMap { it.paragraphs }
        assertTrue(all.any { it.bold && it.text.contains("点击“同意”") })
        assertTrue(all.any { it.text.contains("并非学校、教务系统、趣智校园、易校园、支付宝或拼多多的官方产品") })
        assertTrue(all.any { it.text.contains("不会上传到第三方") || it.text.contains("不上传至第三方") })
        assertTrue(all.any { it.text.contains("开启用水设备可能立即产生费用") })
    }

    @Test
    fun privacyPolicyCoversAllFeaturesPermissionsAndContact() {
        val doc = LegalDocs.privacyPolicy
        assertEquals(7, doc.sections.size)
        val text = (doc.intro + doc.sections.flatMap { listOf(LegalParagraph(it.heading)) + it.paragraphs })
            .joinToString("\n") { it.text }
        listOf("课表查询", "洗澡｜", "饮水机入口", "寝室电费", "快递取件入口").forEach {
            assertTrue("缺少功能说明：$it", text.contains(it))
        }
        listOf("网络", "相机", "蓝牙或附近设备", "位置").forEach {
            assertTrue("缺少权限说明：$it", text.contains(it))
        }
        assertTrue(text.contains("15 个工作日"))
        assertTrue(text.contains(LegalInfo.CONTACT_EMAIL))
    }

    @Test
    fun templatePlaceholdersAreReplacedWithKnownValues() {
        val all = LegalDocs.all.joinToString("\n") { d ->
            d.title + d.meta +
                d.intro.joinToString { it.text } +
                d.sections.joinToString { s -> s.heading + s.paragraphs.joinToString { it.text } }
        }
        listOf("【应用名称】", "【姓名或团队名称】", "【年/月/日】").forEach {
            assertFalse("仍存在未替换的模板占位符：$it", all.contains(it))
        }
        assertTrue(LegalInfo.LEGAL_VERSION.isNotBlank())
        assertTrue(LegalInfo.APP_NAME.isNotBlank())
        assertTrue(LegalInfo.DEVELOPER.isNotBlank())
        assertTrue(LegalInfo.EFFECTIVE_DATE.isNotBlank())
    }
}
