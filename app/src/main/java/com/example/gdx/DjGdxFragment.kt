package com.example.gdx

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.badlogic.gdx.backends.android.AndroidApplicationConfiguration
import com.badlogic.gdx.backends.android.AndroidFragmentApplication
import com.example.audio.DjAudioEngine

/**
 * AndroidFragmentApplication hosting the libGDX OpenGL ES turntable stage
 * so it can be embedded inside Jetpack Compose via AndroidView.
 */
class DjGdxFragment : AndroidFragmentApplication() {
    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val config = AndroidApplicationConfiguration().apply {
            useAccelerometer = false
            useCompass = false
            useGyroscope = false
            useWakelock = true
            numSamples = 2
            r = 8
            g = 8
            b = 8
            a = 8
        }
        return initializeForView(DjGdxStage(DjAudioEngine), config)
    }
}
