/*
 * SPDX-License-Identifier: Apache-2.0
 */

package com.google.android.systemui.keyguard.data.quickaffordance

import com.android.systemui.CoreStartable
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.keyguard.data.quickaffordance.KeyguardQuickAffordanceConfig
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.LogBufferFactory
import com.google.android.systemui.blueflax.BlueflaxLog
import com.google.android.systemui.keyguard.data.repository.BlueflaxQuickAffordanceRepository
import com.google.android.systemui.keyguard.data.repository.BlueflaxQuickAffordanceRepositoryImpl
import com.google.android.systemui.keyguard.shared.flag.BlueflaxQuickAffordanceFlag
import dagger.Binds
import dagger.Lazy
import dagger.Module
import dagger.Provides
import dagger.multibindings.ClassKey
import dagger.multibindings.ElementsIntoSet
import dagger.multibindings.IntoMap

@Module
interface KeyguardDataQuickAffordanceGoogleModule {
    @Binds
    fun bindBlueflaxQuickAffordanceRepository(
        impl: BlueflaxQuickAffordanceRepositoryImpl
    ): BlueflaxQuickAffordanceRepository

    @Binds
    @IntoMap
    @ClassKey(BlueflaxQuickAffordanceCoreStartable::class)
    fun bindBlueflaxQuickAffordanceCoreStartable(
        startable: BlueflaxQuickAffordanceCoreStartable
    ): CoreStartable

    companion object {
        @Provides
        @ElementsIntoSet
        fun provideQuickAffordanceConfigs(
            thermometer: ThermometerQuickAffordanceConfig,
            nowPlaying: NowPlayingQuickAffordanceConfig,
            calendar: CalendarQuickAffordanceConfig,
            calculator: CalculatorQuickAffordanceConfig,
            blueflax: Lazy<BlueflaxQuickAffordanceConfig>,
        ): Set<KeyguardQuickAffordanceConfig> = buildSet {
            add(thermometer)
            add(nowPlaying)
            add(calendar)
            add(calculator)
            if (BlueflaxQuickAffordanceFlag.isEnabled(null)) {
                add(blueflax.get())
            }
        }

        @Provides
        @SysUISingleton
        @BlueflaxLog
        fun provideBlueflaxLogBuffer(factory: LogBufferFactory): LogBuffer =
            factory.create("BlueflaxLog", 50)
    }
}
