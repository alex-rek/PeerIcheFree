package com.arcticfoxapps.peeriche
/** Empty host for device-side subtitle UI tests; absent from Release APKs. */
class SubtitleTestActivity: androidx.activity.ComponentActivity() {
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
}
