package com.zeshan.securesnap

import android.app.Activity
import android.os.Bundle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Invisible activity used by the tile: finishes at once, then captures after the shade has closed. */
class SnapActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = applicationContext
        val scroll = intent.getBooleanExtra("long_scroll",false)
        scope.launch {
            delay(560)
            var tries=0
            while (!HelperAccess.running() && tries++ < 6) delay(100)
            Take.now(app, "tile", scroll=scroll)
        }
        finish()
    }

    private companion object {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    }
}


