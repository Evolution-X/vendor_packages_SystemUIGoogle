/*
 * SPDX-License-Identifier: Apache-2.0
 */

package com.google.android.systemui.keyguard.ui.binder

import android.graphics.Rect
import android.view.ViewGroup
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.android.app.tracing.coroutines.launchTraced as launch
import com.android.keyguard.KeyguardUpdateMonitor
import com.android.systemui.common.ui.domain.interactor.ConfigurationInteractor
import com.android.systemui.graphics.ImageLoader
import com.android.systemui.keyguard.domain.interactor.KeyguardInteractor
import com.android.systemui.keyguard.shared.model.DozeStateModel
import com.android.systemui.keyguard.ui.viewmodel.KeyguardRootViewModel
import com.android.systemui.lifecycle.repeatWhenAttached
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.plugins.FalsingManager
import com.android.systemui.power.domain.interactor.PowerInteractor
import com.android.systemui.res.R as AR
import com.android.systemui.util.concurrency.DelayableExecutor
import com.android.systemui.util.wakelock.DelayedWakeLock
import com.google.android.systemui.ambientmusic.AmbientIndicationContainer
import com.google.android.systemui.keyguard.ui.viewmodel.KeyguardAmbientIndicationViewModel
import java.util.concurrent.Executor
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.flow.filterNotNull

object KeyguardAmbientIndicationAreaViewBinder {

    @JvmStatic
    fun bind(
        viewGroup: ViewGroup,
        viewModel: KeyguardAmbientIndicationViewModel,
        powerInteractor: PowerInteractor,
        keyguardUpdateMonitor: KeyguardUpdateMonitor,
        activityStarter: ActivityStarter,
        delayedWakeLockFactory: DelayedWakeLock.Factory,
        keyguardInteractor: KeyguardInteractor,
        configurationInteractor: ConfigurationInteractor,
        imageLoader: ImageLoader,
        keyguardRootViewModel: KeyguardRootViewModel?,
        falsingManager: FalsingManager,
        mainDelayableExecutor: DelayableExecutor,
        backgroundExecutor: Executor,
    ): DisposableHandle {
        val ambientIndicationArea =
            viewGroup.findViewById<AmbientIndicationContainer>(AR.id.ambient_indication_container)

        ambientIndicationArea?.initializeView(
            powerInteractor,
            keyguardUpdateMonitor,
            activityStarter,
            delayedWakeLockFactory,
            falsingManager,
            mainDelayableExecutor,
            backgroundExecutor,
            imageLoader,
        )

        val disposableHandle = ambientIndicationArea?.repeatWhenAttached {
            repeatOnLifecycle(Lifecycle.State.CREATED) {
                launch {
                    viewModel.indicationAreaTranslationX.collect { x ->
                        ambientIndicationArea.translationX = x
                    }
                }
                launch {
                    viewModel.indicationAreaTranslationY.collect { y ->
                        ambientIndicationArea.translationY = y
                    }
                }
                launch {
                    viewModel.lyricsShowing.collect { showing ->
                        ambientIndicationArea.setShowingLyrics(showing)
                    }
                }
                launch {
                    viewModel.ambientIndicationMusicState.collect { music ->
                        if (music != null) {
                            ambientIndicationArea.setAmbientMusic(
                                music.text,
                                music.openIntent,
                                music.favoritingIntent,
                                music.iconOverride!!,
                                music.skipUnlock == true,
                                music.iconDescription,
                                music.extendedIndication,
                            )
                        } else {
                            ambientIndicationArea.setAmbientMusic(
                                null,
                                null,
                                null,
                                0,
                                false,
                                null,
                                null,
                            )
                        }
                    }
                }
                launch {
                    viewModel.reverseChargingMessage.collect { message ->
                        ambientIndicationArea.setReverseChargingMessage(message)
                    }
                }
                launch {
                    viewModel.wirelessChargingMessage.collect { message ->
                        ambientIndicationArea.setWirelessChargingMessage(message)
                    }
                }
                launch {
                    keyguardInteractor.dozeTransitionModel.collect { dozeTransition ->
                        if (
                            dozeTransition.from == DozeStateModel.INITIALIZED &&
                                dozeTransition.to == DozeStateModel.DOZE_AOD
                        ) {
                            ambientIndicationArea.restoreToCollapsedState()
                        }
                    }
                }
                launch {
                    configurationInteractor.configurationValues.collect { configuration ->
                        ambientIndicationArea.updateContainerWidthOnFoldableDevice(
                            configuration.screenWidthDp,
                            configuration.smallestScreenWidthDp,
                        )
                    }
                }
                launch {
                    keyguardRootViewModel?.lastRootViewTapPosition?.filterNotNull()?.collect { point
                        ->
                        val rect = Rect()
                        ambientIndicationArea.getHitRect(rect)
                        if (!rect.contains(point.x, point.y)) {
                            ambientIndicationArea.restoreToCollapsedState()
                        }
                    }
                }
            }
        }

        return DisposableHandle { disposableHandle?.dispose() }
    }
}
