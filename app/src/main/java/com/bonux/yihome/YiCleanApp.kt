package com.bonux.yihome

import android.app.Application
import com.bonux.yihome.cloud.SessionStore
import com.bonux.yihome.cloud.YiCloudClient

class YiCleanApp : Application() {
    lateinit var sessionStore: SessionStore
        private set
    lateinit var cloudClient: YiCloudClient
        private set

    override fun onCreate() {
        super.onCreate()
        sessionStore = SessionStore(this)
        cloudClient = YiCloudClient()
    }
}
