package com.example

import android.app.Application
import com.example.core.AutomationEngine
import com.example.data.PreferencesRepository

class SheetPilotApp : Application() {
    lateinit var engine: AutomationEngine
        private set

    override fun onCreate() {
        super.onCreate()
        val prefs = PreferencesRepository(this)
        engine = AutomationEngine(this, prefs)
    }

    companion object {
        fun getEngine(context: android.content.Context): AutomationEngine {
            return (context.applicationContext as SheetPilotApp).engine
        }
    }
}
