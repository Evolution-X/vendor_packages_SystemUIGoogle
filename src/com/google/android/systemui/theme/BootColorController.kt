/*
 * SPDX-License-Identifier: Apache-2.0
 */

package com.google.android.systemui.theme

import android.app.ThemeManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.theming.ThemeInfo
import android.os.UserHandle
import android.util.Log
import com.android.systemui.CoreStartable
import com.android.systemui.broadcast.BroadcastDispatcher
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.flags.SystemPropertiesHelper
import com.android.systemui.settings.UserTracker
import java.io.PrintWriter
import java.util.concurrent.Executor
import javax.inject.Inject

/** Writes the boot animation colors to system properties whenever the theme changes. */
@SysUISingleton
class BootColorController
@Inject
constructor(
    private val userTracker: UserTracker,
    private val themeManager: ThemeManager?,
    private val systemPropertiesHelper: SystemPropertiesHelper,
    private val bootAnimationColorsProvider: BootAnimationColorsProvider,
    @Main private val mainExecutor: Executor,
    private val broadcastDispatcher: BroadcastDispatcher,
) : CoreStartable {

    private val themeListener =
        object : ThemeManager.OnThemeChangedListener {
            override fun onThemeChanged(themeInfo: ThemeInfo) {
                setBootColorSystemProps()
            }
        }

    private val bootAnimationStyleReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                setBootColorSystemProps()
            }
        }

    override fun start() {
        if (themeManager == null) {
            Log.d(TAG, "BootColorController disabled: ThemeManager is null")
            return
        }
        Log.d(TAG, "BootColorController start")
        val bootColors = bootAnimationColorsProvider.getBootColors()
        for ((i, color) in bootColors.withIndex()) {
            Log.d(TAG, "Boot animation colors ${i + 1}: $color")
        }
        try {
            themeManager.addOnThemeChangedListener(mainExecutor, themeListener)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to add theme changed listener", e)
        }
        broadcastDispatcher.registerReceiver(
            bootAnimationStyleReceiver,
            IntentFilter(ACTION_BOOTANIM_STYLE_CHANGED),
            mainExecutor,
            UserHandle.ALL,
        )
        setBootColorSystemProps()
    }

    override fun dump(pw: PrintWriter, args: Array<out String>) {
        pw.println("BootColorController:")
        bootAnimationColorsProvider.dump(pw)
    }

    private fun setBootColorSystemProps() {
        if (userTracker.userId != UserHandle.USER_SYSTEM) {
            return
        }
        try {
            val bootColors = bootAnimationColorsProvider.getBootColors()
            for ((i, color) in bootColors.withIndex()) {
                systemPropertiesHelper.set("persist.bootanim.color${i + 1}", color.toString())
                Log.d(TAG, "Writing boot animation colors ${i + 1}: ${Integer.toHexString(color)}")
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "Cannot set sysprop. Look for 'init' and 'dmesg' logs for more info.")
        }
    }

    private companion object {
        const val TAG = "BootColorController"
        const val ACTION_BOOTANIM_STYLE_CHANGED =
            "org.evolution.intent.action.BOOTANIM_STYLE_CHANGED"
    }
}
