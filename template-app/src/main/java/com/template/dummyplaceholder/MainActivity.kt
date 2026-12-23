package com.template.dummyplaceholder

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.TextView

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val label = applicationInfo.loadLabel(packageManager)
        val tv = TextView(this).apply {
            text = "$label\n($packageName)"
            textSize = 20f
            gravity = Gravity.CENTER
        }
        setContentView(tv)
    }
}
