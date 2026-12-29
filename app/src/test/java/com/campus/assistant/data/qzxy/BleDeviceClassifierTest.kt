package com.campus.assistant.data.qzxy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BleDeviceClassifierTest {

    private fun info(
        name: String? = null,
        bigTypeId: Int? = null,
        bigTypeName: String? = null
    ) = DeviceInfo(deviceName = name, bigTypeId = bigTypeId, bigTypeName = bigTypeName)

    @Test
    fun `bigTypeId 5 is always drinking water`() {
        assertEquals(DeviceKind.WATER, BleDeviceClassifier.kindOf(info(name = "热水表-1栋", bigTypeId = 5)))
        assertEquals(DeviceKind.WATER, BleDeviceClassifier.kindOf(info(name = null, bigTypeId = 5)))
    }

    @Test
    fun `shower devices are not classified as drinking water`() {
        val names = listOf(
            "热水表-11号学生公寓湖北师范大学文理学院-1层-103房",
            "热水表-11号学生公寓湖北师范大学文理学院-1层-108房",
            "热水器-3号楼-2层",
            "淋浴间-1楼",
            "浴室入口",
            "洗手台-2层",
            "水控器-5栋"
        )
        names.forEach { name ->
            assertEquals("应分类为洗澡: $name", DeviceKind.SHOWER, BleDeviceClassifier.kindOf(info(name = name)))
        }
    }

    @Test
    fun `drinking water devices are not classified as shower`() {
        val names = listOf(
            "直饮水机-教学楼1层",
            "饮水机-2号楼",
            "开水房-3层",
            "冷水机-1层",
            "温水机-4层",
            "净水机-5层",
            "净饮机-6层",
            "热水机-2层"
        )
        names.forEach { name ->
            assertEquals("应分类为饮水机: $name", DeviceKind.WATER, BleDeviceClassifier.kindOf(info(name = name)))
        }
    }

    @Test
    fun `unknown devices return null instead of guessing`() {
        assertNull(BleDeviceClassifier.kindOf(null))
        assertNull(BleDeviceClassifier.kindOf(info(name = "KLCXKJ-Water")))
        assertNull(BleDeviceClassifier.kindOf(info(name = "", bigTypeName = "")))
        assertNull(BleDeviceClassifier.kindOf(info(name = "", bigTypeId = 1)))
    }

    @Test
    fun `device name takes priority and bigTypeName is used as fallback`() {
        assertEquals(DeviceKind.SHOWER, BleDeviceClassifier.kindOf(info(name = "热水表-1栋", bigTypeName = "饮水机")))
        assertEquals(DeviceKind.WATER, BleDeviceClassifier.kindOf(info(name = " ", bigTypeName = "直饮水机")))
        assertEquals(DeviceKind.SHOWER, BleDeviceClassifier.kindOf(info(bigTypeName = "热水器")))
    }
}
