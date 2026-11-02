package com.extrack.app.util

import android.os.Build
import android.view.View
import android.view.Window
import android.view.WindowInsets

object SystemBarInsets {
    fun apply(window: Window, content: View) {
        if (Build.VERSION.SDK_INT < 35) return
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        content.setOnApplyWindowInsetsListener { view, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        content.requestApplyInsets()
    }
}
