package com.campus.assistant

import android.app.Application
import android.content.Context
import com.campus.assistant.core.security.SecureStore
import com.campus.assistant.core.security.UserStore
import com.campus.assistant.data.edu.EduRepository
import com.campus.assistant.data.electricity.ElectricityRepository
import com.campus.assistant.data.qzxy.QzxyRepository

class CampusApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

class AppContainer(context: Context) {
    val secureStore = SecureStore(context)
    val userStore = UserStore(context)
    val eduRepository = EduRepository(secureStore, userStore)
    val qzxyRepository = QzxyRepository(secureStore, userStore)
    val electricityRepository = ElectricityRepository(secureStore, userStore)
}
