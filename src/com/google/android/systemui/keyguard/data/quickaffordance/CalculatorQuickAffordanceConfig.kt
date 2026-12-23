/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright (C) 2026 FundamentalOS
 */

package com.google.android.systemui.keyguard.data.quickaffordance

import android.content.Context
import android.content.Intent
import com.android.systemui.animation.Expandable
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.keyguard.data.quickaffordance.KeyguardQuickAffordanceConfig
import com.android.systemui.keyguard.shared.quickaffordance.ActivationState
import com.android.systemui.shade.ShadeDisplayAware
import com.google.android.systemui.res.R
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/** Lock screen quick affordance that opens the default calculator app. */
@SysUISingleton
class CalculatorQuickAffordanceConfig
@Inject
constructor(@ShadeDisplayAware private val context: Context) : KeyguardQuickAffordanceConfig {

    override val key: String = "calculator"

    override val pickerIconResourceId: Int = R.drawable.ic_calculator_lockscreen

    private val launchIntent =
        Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALCULATOR)

    private val isTargetAvailable: Boolean
        get() = context.packageManager.resolveActivity(launchIntent, 0) != null

    override val lockScreenState: Flow<KeyguardQuickAffordanceConfig.LockScreenState>
        get() =
            flowOf(
                if (isTargetAvailable) {
                    KeyguardQuickAffordanceConfig.LockScreenState.Visible(
                        icon =
                            Icon.Resource(
                                R.drawable.ic_calculator_lockscreen,
                                ContentDescription.Resource(
                                    R.string.calculator_quick_affordance_label
                                ),
                            ),
                        activationState = ActivationState.NotSupported,
                    )
                } else {
                    KeyguardQuickAffordanceConfig.LockScreenState.Hidden
                }
            )

    override fun pickerName(): String =
        context.getString(R.string.calculator_quick_affordance_label)

    override suspend fun getPickerScreenState(): KeyguardQuickAffordanceConfig.PickerScreenState =
        if (isTargetAvailable) {
            KeyguardQuickAffordanceConfig.PickerScreenState.Default()
        } else {
            KeyguardQuickAffordanceConfig.PickerScreenState.UnavailableOnDevice
        }

    override fun onTriggered(
        expandable: Expandable?
    ): KeyguardQuickAffordanceConfig.OnTriggeredResult =
        KeyguardQuickAffordanceConfig.OnTriggeredResult.StartActivity(
            launchIntent,
            canShowWhileLocked = false,
        )
}
