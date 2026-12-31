package com.dha.axisforge.ui.widget

import android.content.Context
import android.view.View

fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

fun View.dp(value: Int): Int = context.dp(value)
