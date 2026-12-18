package com.example.virtualdogwalk.p4e7a91c2.platform

import android.app.Application
import com.pico.spatial.ui.foundation.dsl.launch
import com.example.virtualdogwalk.p4e7a91c2.mainApp

class SpatialApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        launch(::mainApp)
    }
}
