package com.campus.assistant.ui.legal

/**
 * 协议与隐私政策的可配置信息。
 *
 * 协议内容有重大变更时修改 [LEGAL_VERSION]，App 会在下次打开时重新弹出同意页。
 */
object LegalInfo {
    const val APP_NAME = "湖师大文理助手"
    const val DEVELOPER = "湖师大文理助手开发团队"
    const val LEGAL_VERSION = "1.0"
    const val EFFECTIVE_DATE = "2026-12-29"
    const val CONTACT_EMAIL = "2070171673@qq.com"
    const val FEEDBACK_CHANNEL = "2070171673@qq.com（邮箱）"
    const val PROJECT_URL = "https://github.com/YuXiaJianWen/campus-assistant"
}

data class LegalParagraph(val text: String, val bold: Boolean = false)

data class LegalSection(val heading: String, val paragraphs: List<LegalParagraph>)

data class LegalDoc(
    val tabTitle: String,
    val title: String,
    val meta: String,
    val intro: List<LegalParagraph>,
    val sections: List<LegalSection>
)

object LegalDocs {
    val userAgreement: LegalDoc = LegalDoc(
        tabTitle = "用户协议与免责声明",
        title = "${LegalInfo.APP_NAME}用户协议与免责声明",
        meta = "开发者：${LegalInfo.DEVELOPER} · 版本 ${LegalInfo.LEGAL_VERSION} · 生效日期：${LegalInfo.EFFECTIVE_DATE}",
        intro = listOf(
            LegalParagraph(
                "欢迎使用${LegalInfo.APP_NAME}（下称“本应用”）。使用前请仔细阅读本协议，特别是加粗条款。" +
                    "点击“同意”表示您已阅读、理解并接受本协议。如不同意，请停止使用。" +
                    "未满 18 周岁的用户，应在监护人同意后使用。",
                bold = true
            )
        ),
        sections = listOf(
            LegalSection(
                "一、应用性质",
                listOf(
                    LegalParagraph(
                        "本应用是为方便学生查询和使用校园服务而开发的第三方工具，提供课表查询、洗澡设备使用、" +
                            "饮水机支付宝小程序快捷入口、寝室电费查询、快递取件页面跳转等功能。"
                    ),
                    LegalParagraph(
                        "本应用并非学校、教务系统、趣智校园、易校园、支付宝或拼多多的官方产品，除另有书面说明外，" +
                            "与上述各方不存在隶属、代理或合作关系。相关名称和标识归各自权利人所有。",
                        bold = true
                    )
                )
            ),
            LegalSection(
                "二、账号与安全",
                listOf(
                    LegalParagraph("1. 您应仅使用本人的账号，不得冒用、盗用他人账号。"),
                    LegalParagraph(
                        "2. 本应用使用您提供的登录凭据访问相应平台，凭据加密保存在您的设备本地，不上传至第三方。",
                        bold = true
                    ),
                    LegalParagraph("3. 请妥善保管手机和账号。发现异常时，请及时修改密码并退出登录。"),
                    LegalParagraph("4. 使用第三方工具登录，可能受到学校或相关平台规则的限制。请您先确认有关规定。")
                )
            ),
            LegalSection(
                "三、数据准确性",
                listOf(
                    LegalParagraph("1. 课表、余额、电费等数据来自相应平台，可能存在延迟、缺失或错误。"),
                    LegalParagraph("2. 上课时间、地点和考试安排以学校正式通知为准；账户余额、电费和扣费记录以相应官方平台为准。"),
                    LegalParagraph("3. 电费预警仅为辅助提醒，不保证及时送达或显示。请自行关注余额，避免停电。")
                )
            ),
            LegalSection(
                "四、设备使用与费用",
                listOf(
                    LegalParagraph("1. 扫码或蓝牙连接前，请核对设备名称和位置，避免开启他人正在使用的设备。"),
                    LegalParagraph(
                        "2. 开启用水设备可能立即产生费用。使用完毕请确认设备已关闭、订单已结束。",
                        bold = true
                    ),
                    LegalParagraph("3. 充值、扣费和退款由相应平台按其规则处理。本应用不代收任何款项。"),
                    LegalParagraph("4. 出现重复扣费或设备无法关闭时，请立即联系设备运营方，并可向我们反馈。")
                )
            ),
            LegalSection(
                "五、权限与个人信息",
                listOf(
                    LegalParagraph(
                        "本应用可能在相应功能中使用网络、相机（扫码）、蓝牙及位置相关权限（搜索附近设备）。" +
                            "拒绝某项权限只影响对应功能。个人信息的收集、使用、保存和删除规则，详见单独的《隐私政策》。"
                    )
                )
            ),
            LegalSection(
                "六、用户行为规范",
                listOf(
                    LegalParagraph("您不得利用本应用实施下列行为："),
                    LegalParagraph("· 访问、获取或修改他人的账号和数据；"),
                    LegalParagraph("· 攻击、干扰学校或第三方平台，或高频批量请求接口；"),
                    LegalParagraph("· 绕过计费、篡改余额或订单；"),
                    LegalParagraph("· 传播植入恶意代码的修改版本，或从事其他违法活动。"),
                    LegalParagraph("违反上述约定造成的后果，由行为人依法承担责任。")
                )
            ),
            LegalSection(
                "七、服务变更与责任限制",
                listOf(
                    LegalParagraph("1. 学校或第三方平台调整接口、规则，或发生系统维护、网络故障、不可抗力时，本应用的部分或全部功能可能中断或停止。"),
                    LegalParagraph("2. 我们会在合理范围内维护本应用、修复问题，但不保证服务持续无中断、完全无错误。"),
                    LegalParagraph("3. 对于并非由我们过错造成的损失，例如第三方平台故障、您的设备异常、账号保管不当等，我们在法律允许的范围内不承担责任。"),
                    LegalParagraph("4. 本协议任何条款均不免除或限制我们因造成人身损害，或因故意、重大过失造成财产损失而应承担的责任，也不排除您依法享有的权利。")
                )
            ),
            LegalSection(
                "八、协议更新与终止",
                listOf(
                    LegalParagraph(
                        "本协议有重大变更时，我们会在应用内弹窗提示。您不同意更新内容的，可以停止使用、退出账号并卸载本应用。"
                    )
                )
            ),
            LegalSection(
                "九、法律适用与联系方式",
                listOf(
                    LegalParagraph("本协议适用中华人民共和国法律。发生争议时，双方先协商解决；协商不成的，可向有管辖权的人民法院起诉。"),
                    LegalParagraph("联系邮箱：${LegalInfo.CONTACT_EMAIL}"),
                    LegalParagraph("反馈渠道：${LegalInfo.FEEDBACK_CHANNEL}"),
                    LegalParagraph("项目主页：${LegalInfo.PROJECT_URL}")
                )
            )
        )
    )

    val privacyPolicy: LegalDoc = LegalDoc(
        tabTitle = "隐私政策",
        title = "${LegalInfo.APP_NAME}隐私政策",
        meta = "更新日期：${LegalInfo.EFFECTIVE_DATE} · 生效日期：${LegalInfo.EFFECTIVE_DATE}",
        intro = listOf(
            LegalParagraph(
                "本应用由${LegalInfo.DEVELOPER}（下称“我们”）开发运营。本政策说明我们如何处理您的个人信息。请特别阅读加粗内容。"
            )
        ),
        sections = listOf(
            LegalSection(
                "一、各功能处理的信息",
                listOf(
                    LegalParagraph(
                        "课表查询｜处理的信息：学号、教务密码、课程、教师、教室、上课时间；用途：登录教务系统并展示课表；" +
                            "拒绝提供的影响：无法同步课表。",
                        bold = true
                    ),
                    LegalParagraph(
                        "洗澡｜处理的信息：手机号、登录凭据、账户余额、常用设备、订单记录；用途：查询余额、开启洗澡设备；" +
                            "拒绝提供的影响：无法使用洗澡快捷开关。"
                    ),
                    LegalParagraph(
                        "饮水机入口｜处理的信息：不收集信息，仅跳转至支付宝「趣智校园」小程序；用途：打开支付宝「趣智校园」小程序；" +
                            "拒绝提供的影响：无法使用快捷跳转，仍可自行打开支付宝操作。"
                    ),
                    LegalParagraph(
                        "寝室电费｜处理的信息：易校园登录凭据、楼栋和寝室号、电费余额及历史记录；用途：查询电费、展示趋势、低余额提醒；" +
                            "拒绝提供的影响：无法查询电费。"
                    ),
                    LegalParagraph("快递取件入口｜处理的信息：不收集信息，仅跳转至拼多多；用途：打开取件页面；拒绝提供的影响：无法使用快捷跳转。")
                )
            ),
            LegalSection(
                "二、设备权限",
                listOf(
                    LegalParagraph("网络｜使用场景：登录、查询数据与检查应用更新；说明：联网功能所必需。"),
                    LegalParagraph("相机｜使用场景：扫描设备二维码；说明：仅在扫码时调用，不保存画面。"),
                    LegalParagraph("蓝牙或附近设备｜使用场景：搜索附近用水设备；说明：仅在您主动搜索时调用。"),
                    LegalParagraph("位置｜使用场景：部分安卓版本搜索蓝牙设备时要求；说明：不记录您的行踪轨迹。"),
                    LegalParagraph("权限均在用到相应功能时申请。您可以在系统设置中随时关闭，不影响其他功能。")
                )
            ),
            LegalSection(
                "三、保存与保护",
                listOf(
                    LegalParagraph(
                        "1. 登录凭据加密保存在您的设备本地。登录时，凭据会发送给对应的教务系统、趣智校园或易校园，用于身份验证。" +
                            "我们不将其上传至自己的服务器。",
                        bold = true
                    ),
                    LegalParagraph("2. 课表、余额和历史记录保存在本机，保存至您退出登录、清除应用数据或卸载应用为止。"),
                    LegalParagraph("3. 任何保护措施都无法保证绝对安全。发生个人信息安全事件时，我们会依法采取补救措施并通知您。")
                )
            ),
            LegalSection(
                "四、第三方服务与 SDK",
                listOf(
                    LegalParagraph("您使用相应功能时，信息由本应用与下列平台直接交互。各平台按其自身的隐私政策处理信息。"),
                    LegalParagraph("学校教务系统｜涉及信息：账号、密码、课表查询请求｜隐私政策：以学校教务系统官方公布为准。"),
                    LegalParagraph("趣智校园｜涉及信息：手机号、凭据、设备与订单信息｜隐私政策：以趣智校园官方公布为准。"),
                    LegalParagraph("支付宝（跳转趣智校园小程序使用饮水机）｜涉及信息：仅跳转打开支付宝，本应用不收集饮水信息｜隐私政策：以支付宝官方公布为准。"),
                    LegalParagraph("易校园｜涉及信息：凭据、寝室与电费查询请求｜隐私政策：以易校园官方公布为准。"),
                    LegalParagraph("拼多多｜涉及信息：仅跳转打开官方页面，本应用不收集信息｜隐私政策：以拼多多官方公布为准。"),
                    LegalParagraph("GitHub（应用更新检查与公告读取）｜涉及信息：仅请求最新版本信息、公告文件并下载安装包，不携带账号或个人信息｜隐私政策：以 GitHub 官方公布为准。"),
                    LegalParagraph("本应用未集成广告、统计或其他第三方 SDK。"),
                    LegalParagraph(
                        "除上述功能所必需、取得您的单独同意或法律法规另有规定外，我们不向他人提供您的个人信息。" +
                            "我们不出售个人信息，不用于广告推送，也不向境外传输。",
                        bold = true
                    )
                )
            ),
            LegalSection(
                "五、您的权利",
                listOf(
                    LegalParagraph("1. 您可以查阅、复制、更正、删除您的个人信息，或撤回同意。"),
                    LegalParagraph("2. 在本应用内退出登录，可删除本机保存的相应凭据和数据；卸载应用会清除本地数据。"),
                    LegalParagraph("3. 教务、趣智校园、易校园账号的注销及其服务器数据删除，需向对应平台申请。"),
                    LegalParagraph("4. 您也可以通过下方邮箱联系我们，我们将在 15 个工作日内答复。"),
                    LegalParagraph("联系邮箱：${LegalInfo.CONTACT_EMAIL}")
                )
            ),
            LegalSection(
                "六、未成年人保护",
                listOf(
                    LegalParagraph(
                        "未满 18 周岁的用户应在监护人指导下使用。不满 14 周岁未成年人的个人信息属于敏感个人信息，须经监护人同意后方可使用本应用。"
                    )
                )
            ),
            LegalSection(
                "七、政策更新与联系我们",
                listOf(
                    LegalParagraph(
                        "处理目的、方式或信息种类发生变化时，我们会更新本政策并在应用内提示；依法需要重新取得同意的，会再次征得您的同意。"
                    ),
                    LegalParagraph("联系邮箱：${LegalInfo.CONTACT_EMAIL}"),
                    LegalParagraph("反馈渠道：${LegalInfo.FEEDBACK_CHANNEL}"),
                    LegalParagraph("项目主页：${LegalInfo.PROJECT_URL}")
                )
            )
        )
    )

    val all: List<LegalDoc> = listOf(userAgreement, privacyPolicy)
}
