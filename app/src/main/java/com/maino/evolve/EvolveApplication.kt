package com.maino.evolve

import android.app.Application
import com.maino.evolve.di.appModule
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin

class EvolveApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        startKoin {
            androidContext(this@EvolveApplication)
            modules(appModule)
        }
    }
}
