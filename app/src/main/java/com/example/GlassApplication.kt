package com.example

import android.app.Application
import com.example.engine.EngineRuntime

class GlassApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        if (getProcessName() != packageName) {
            EngineRuntime.initializeAuxiliaryProcess(this)
        }
    }
}
