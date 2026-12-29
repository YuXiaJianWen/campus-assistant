package com.campus.assistant

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.campus.assistant.ui.AppRoot
import com.campus.assistant.ui.legal.AgreementStore
import com.campus.assistant.ui.legal.LegalGate
import com.campus.assistant.ui.legal.LegalViewer
import com.campus.assistant.ui.theme.CampusTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            CampusTheme {
                // 首次打开（或协议版本更新）时必须先同意协议，同意前不初始化任何业务页面
                var accepted by rememberSaveable {
                    mutableStateOf(AgreementStore.isAccepted(applicationContext))
                }
                var showLegal by rememberSaveable { mutableStateOf(false) }
                if (!accepted) {
                    LegalGate(
                        onAgree = {
                            AgreementStore.accept(applicationContext)
                            accepted = true
                        },
                        onDecline = { finishAffinity() }
                    )
                } else {
                    Box(Modifier.fillMaxSize()) {
                        AppRoot(onOpenLegal = { showLegal = true })
                        if (showLegal) {
                            LegalViewer(onBack = { showLegal = false })
                        }
                    }
                }
            }
        }
    }
}
