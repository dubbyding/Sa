package com.rajmaharjan

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity

/**
 * App entry point. UI shell only — no mesh logic yet.
 *
 * The mesh implementation is split across the layer packages under
 * [com.rajmaharjan]: ble, connection, routing, channel, security, audio,
 * serialization. See .claude/context/services/app.md.
 */
class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
    }
}
