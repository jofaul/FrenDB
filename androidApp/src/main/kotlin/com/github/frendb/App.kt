package com.github.frendb

import android.app.Application
import com.github.frendb.di.AppContainer

class App : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(androidPlatformDependencies(this))
    }
}
