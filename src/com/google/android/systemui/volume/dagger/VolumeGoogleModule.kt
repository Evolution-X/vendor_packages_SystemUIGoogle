/*
 * SPDX-License-Identifier: Apache-2.0
 */

package com.google.android.systemui.volume.dagger

import android.content.BroadcastReceiver
import com.android.systemui.CoreStartable
import com.android.systemui.axion.volume.dagger.AxionVolumeSubcomponentModule
import com.android.systemui.cos.CosVolumeModule
import com.android.systemui.plugins.VolumeDialog
import com.android.systemui.statusbar.policy.ConfigurationController
import com.android.systemui.volume.VolumeComponent
import com.android.systemui.volume.VolumeDialogComponent
import com.android.systemui.volume.VolumePanelDialogReceiver
import com.android.systemui.volume.VolumeUI
import com.android.systemui.volume.dagger.AncModule
import com.android.systemui.volume.dagger.AudioModule
import com.android.systemui.volume.dagger.AudioSharingModule
import com.android.systemui.volume.dagger.CaptioningModule
import com.android.systemui.volume.dagger.MediaDevicesModule
import com.android.systemui.volume.dialog.VolumeDialogPlugin
import com.android.systemui.volume.dialog.dagger.factory.VolumeDialogPluginComponentFactory
import com.android.systemui.volume.panel.dagger.factory.VolumePanelComponentFactory
import com.google.android.systemui.volume.dialog.dagger.GoogleVolumeDialogPluginComponent
import com.google.android.systemui.volume.panel.dagger.GoogleVolumePanelComponent
import dagger.Binds
import dagger.Module
import dagger.multibindings.ClassKey
import dagger.multibindings.IntoMap
import dagger.multibindings.IntoSet

/** [com.android.systemui.volume.dagger.VolumeModule] with the Google volume panel and dialog. */
@Module(
    includes =
        [
            AudioModule::class,
            AudioSharingModule::class,
            AncModule::class,
            AxionVolumeSubcomponentModule::class,
            CaptioningModule::class,
            CosVolumeModule::class,
            MediaDevicesModule::class,
            SpatializerGoogleModule::class,
        ],
    subcomponents = [GoogleVolumePanelComponent::class, GoogleVolumeDialogPluginComponent::class],
)
interface VolumeGoogleModule {

    @Binds
    @IntoMap
    @ClassKey(VolumePanelDialogReceiver::class)
    fun bindVolumePanelDialogReceiver(receiver: VolumePanelDialogReceiver): BroadcastReceiver

    @Binds
    @IntoMap
    @ClassKey(VolumeUI::class)
    fun bindVolumeUIStartable(impl: VolumeUI): CoreStartable

    @Binds
    @IntoSet
    fun bindVolumeUIConfigChanges(impl: VolumeUI): ConfigurationController.ConfigurationListener

    @Binds fun provideVolumeComponent(volumeDialogComponent: VolumeDialogComponent): VolumeComponent

    @Binds
    fun bindVolumePanelComponentFactory(
        impl: GoogleVolumePanelComponent.Factory
    ): VolumePanelComponentFactory

    @Binds
    fun bindVolumeDialogPluginComponentFactory(
        impl: GoogleVolumeDialogPluginComponent.Factory
    ): VolumeDialogPluginComponentFactory

    @Binds fun bindVolumeDialog(impl: VolumeDialogPlugin): VolumeDialog
}
